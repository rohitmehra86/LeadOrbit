"use client";

import { useEffect, useRef, useState } from "react";
import { importLibrary, setOptions } from "@googlemaps/js-api-loader";
import {
  TerraDraw,
  TerraDrawPolygonMode,
  TerraDrawSelectMode,
} from "terra-draw";
import { TerraDrawGoogleMapsAdapter } from "terra-draw-google-maps-adapter";
import {
  AudienceRegion,
  createPolygonRegion,
  createRadiusRegion,
  validatePolygon,
} from "@/lib/audienceRegions";

type PendingPlace = { name: string; lat: number; lng: number; placeId?: string; address?: string };

type Props = {
  apiKey: string;
  regions: AudienceRegion[];
  selectedId: string | null;
  radiusForNew: number;
  drawMode: "none" | "radius" | "polygon";
  cityHint: string;
  onSelect: (id: string | null) => void;
  onAddRadius: (region: AudienceRegion) => void;
  onUpdateRegion: (id: string, patch: Partial<AudienceRegion>) => void;
  onAddPolygon: (region: AudienceRegion) => void;
  onError: (message: string) => void;
  onMapReady?: (ready: boolean) => void;
  pendingPlace: PendingPlace | null;
  onPendingPlace: (place: PendingPlace | null) => void;
  searchQuery: string;
};

/**
 * Live Google Maps audience canvas:
 * - Native Circle overlays for independent radius regions (drag center + editable radius)
 * - Terra Draw Google adapter for polygon create/edit (not deprecated DrawingManager)
 */
export function GoogleAudienceMap({
  apiKey,
  regions,
  selectedId,
  radiusForNew,
  drawMode,
  cityHint,
  onSelect,
  onAddRadius,
  onUpdateRegion,
  onAddPolygon,
  onError,
  onMapReady,
  pendingPlace,
  onPendingPlace,
  searchQuery,
}: Props) {
  const containerRef = useRef<HTMLDivElement>(null);
  const mapRef = useRef<google.maps.Map | null>(null);
  const circlesRef = useRef<Map<string, google.maps.Circle>>(new Map());
  const drawRef = useRef<TerraDraw | null>(null);
  const regionsRef = useRef(regions);
  const [loadState, setLoadState] = useState<"loading" | "ready" | "error">("loading");
  const suppressCircleSync = useRef(false);

  regionsRef.current = regions;

  useEffect(() => {
    let cancelled = false;
    let draw: TerraDraw | null = null;

    async function boot() {
      if (!containerRef.current || !apiKey) return;
      try {
        setOptions({
          key: apiKey,
          v: "weekly",
          libraries: ["places", "geometry"],
        });
        const { Map } = await importLibrary("maps");
        await importLibrary("places");
        if (cancelled || !containerRef.current) return;

        const map = new Map(containerRef.current, {
          center: { lat: 18.5204, lng: 73.8567 },
          zoom: 12,
          mapTypeControl: false,
          streetViewControl: false,
          fullscreenControl: true,
          gestureHandling: "greedy",
          styles: [
            { featureType: "poi", stylers: [{ visibility: "off" }] },
            { featureType: "transit", stylers: [{ visibility: "off" }] },
          ],
        });
        mapRef.current = map;

        // Terra Draw binds to Maps' internal z-index:3 pane via addEventListener.
        // That pane is null until the map finishes its first layout/idle.
        await waitForMapIdle(map);
        if (cancelled) return;
        const paneReady = await waitForMapEventPane(map, 8000);
        if (cancelled) return;

        if (paneReady) {
          try {
            const adapter = new TerraDrawGoogleMapsAdapter({
              map,
              lib: google.maps,
              coordinatePrecision: 6,
            });
            draw = new TerraDraw({
              adapter,
              modes: [
                new TerraDrawSelectMode({
                  flags: {
                    polygon: {
                      feature: {
                        draggable: true,
                        coordinates: {
                          midpoints: true,
                          draggable: true,
                          deletable: true,
                        },
                      },
                    },
                  },
                }),
                new TerraDrawPolygonMode({
                  pointerDistance: 24,
                }),
              ],
            });
            draw.start();
            draw.setMode("select");
            drawRef.current = draw;

            draw.on("finish", (id) => {
              const snapshot = draw!.getSnapshot();
              const feature = snapshot.find((f) => f.id === id);
              if (!feature || feature.geometry.type !== "Polygon") return;
              const ring = feature.geometry.coordinates[0] as Array<[number, number]>;
              const err = validatePolygon(ring);
              if (err) {
                onError(err);
                try {
                  draw!.removeFeatures([id]);
                } catch {
                  /* ignore */
                }
                return;
              }
              try {
                const region = createPolygonRegion({
                  name: `Custom area ${regionsRef.current.filter((r) => r.regionType === "polygon").length + 1}`,
                  coordinates: ring,
                });
                onAddPolygon(region);
                draw!.removeFeatures([id]);
                draw!.setMode("select");
              } catch (e) {
                onError(e instanceof Error ? e.message : "Invalid polygon");
              }
            });

            draw.on("change", () => {
              const snapshot = draw!.getSnapshot();
              for (const f of snapshot) {
                if (f.geometry.type !== "Polygon") continue;
                const regionId = String(f.properties?.leadorbitId || f.id);
                const existing = regionsRef.current.find((r) => r.id === regionId);
                if (!existing || existing.regionType !== "polygon") continue;
                const ring = f.geometry.coordinates[0] as Array<[number, number]>;
                const err = validatePolygon(ring);
                if (err) continue;
                onUpdateRegion(regionId, {
                  geometry: { type: "Polygon", coordinates: [ring] },
                });
              }
            });
          } catch (drawErr) {
            // Map + radius search still work without polygon draw.
            onError(
              drawErr instanceof Error
                ? `Polygon draw unavailable: ${drawErr.message}`
                : "Polygon draw unavailable — radius search still works.",
            );
          }
        }

        map.addListener("click", (e: google.maps.MapMouseEvent) => {
          if (drawRef.current?.getMode() === "polygon") return;
          if (drawMode === "radius" && e.latLng) {
            onPendingPlace({
              name: cityHint || "Selected point",
              lat: e.latLng.lat(),
              lng: e.latLng.lng(),
            });
          }
        });

        setLoadState("ready");
        onMapReady?.(true);
      } catch (e) {
        setLoadState("error");
        onMapReady?.(false);
        onError(
          e instanceof Error
            ? `Google Maps failed to load: ${e.message}`
            : "Google Maps failed to load. Check API key, billing, and referrer restrictions.",
        );
      }
    }

    void boot();
    return () => {
      cancelled = true;
      try {
        draw?.stop();
      } catch {
        /* ignore */
      }
      drawRef.current = null;
      circlesRef.current.forEach((c) => c.setMap(null));
      circlesRef.current.clear();
      mapRef.current = null;
      onMapReady?.(false);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps -- boot once per apiKey
  }, [apiKey]);

  // Sync draw mode
  useEffect(() => {
    const draw = drawRef.current;
    if (!draw || loadState !== "ready") return;
    if (drawMode === "polygon") {
      draw.setMode("polygon");
    } else {
      draw.setMode("select");
    }
  }, [drawMode, loadState]);

  // Sync circles + terra polygons from regions
  useEffect(() => {
    const map = mapRef.current;
    if (!map || loadState !== "ready" || suppressCircleSync.current) return;
    const g = window.google;
    if (!g?.maps) return;

    const seen = new Set<string>();
    for (const r of regions) {
      if (r.regionType !== "radius" || !r.center || !r.radiusKm) continue;
      seen.add(r.id);
      let circle = circlesRef.current.get(r.id);
      if (!circle) {
        circle = new g.maps.Circle({
          map,
          center: r.center,
          radius: r.radiusKm * 1000,
          editable: true,
          draggable: true,
          fillColor: "#2563eb",
          fillOpacity: r.id === selectedId ? 0.28 : 0.16,
          strokeColor: r.id === selectedId ? "#1d4ed8" : "#3b82f6",
          strokeWeight: r.id === selectedId ? 3 : 2,
        });
        circle.addListener("click", () => onSelect(r.id));
        circle.addListener("center_changed", () => {
          const c = circle!.getCenter();
          if (!c) return;
          suppressCircleSync.current = true;
          onUpdateRegion(r.id, {
            center: { lat: c.lat(), lng: c.lng() },
            geometry: { type: "Point", coordinates: [c.lng(), c.lat()] },
          });
          queueMicrotask(() => {
            suppressCircleSync.current = false;
          });
        });
        circle.addListener("radius_changed", () => {
          const meters = circle!.getRadius();
          suppressCircleSync.current = true;
          onUpdateRegion(r.id, { radiusKm: Math.max(0.1, Math.round((meters / 1000) * 10) / 10) });
          queueMicrotask(() => {
            suppressCircleSync.current = false;
          });
        });
        circlesRef.current.set(r.id, circle);
      } else {
        const c = circle.getCenter();
        if (
          !c ||
          Math.abs(c.lat() - r.center.lat) > 1e-6 ||
          Math.abs(c.lng() - r.center.lng) > 1e-6
        ) {
          circle.setCenter(r.center);
        }
        const want = r.radiusKm * 1000;
        if (Math.abs(circle.getRadius() - want) > 5) {
          circle.setRadius(want);
        }
        circle.setOptions({
          fillOpacity: r.id === selectedId ? 0.28 : 0.16,
          strokeColor: r.id === selectedId ? "#1d4ed8" : "#3b82f6",
          strokeWeight: r.id === selectedId ? 3 : 2,
        });
      }
    }
    for (const [id, circle] of circlesRef.current) {
      if (!seen.has(id)) {
        circle.setMap(null);
        circlesRef.current.delete(id);
      }
    }

    // Restore polygons into Terra Draw (read-only sync of missing features)
    const draw = drawRef.current;
    if (draw) {
      const snapshot = draw.getSnapshot();
      const terraIds = new Set(snapshot.map((f) => String(f.properties?.leadorbitId || f.id)));
      for (const r of regions) {
        if (r.regionType !== "polygon" || r.geometry.type !== "Polygon") continue;
        if (terraIds.has(r.id)) continue;
        try {
          draw.addFeatures([
            {
              type: "Feature",
              id: r.id,
              geometry: r.geometry,
              properties: {
                mode: "polygon",
                leadorbitId: r.id,
              },
            },
          ]);
        } catch {
          /* adapter may reject during mode switch */
        }
      }
      // Remove terra features deleted from regions
      const regionPolyIds = new Set(
        regions.filter((r) => r.regionType === "polygon").map((r) => r.id),
      );
      for (const f of draw.getSnapshot()) {
        const lid = String(f.properties?.leadorbitId || f.id);
        if (f.geometry.type === "Polygon" && !regionPolyIds.has(lid)) {
          try {
            draw.removeFeatures([f.id!]);
          } catch {
            /* ignore */
          }
        }
      }
    }
  }, [regions, selectedId, loadState, onSelect, onUpdateRegion]);

  // Fit bounds
  useEffect(() => {
    const map = mapRef.current;
    if (!map || loadState !== "ready" || !window.google) return;
    if (!regions.length) return;
    const bounds = new google.maps.LatLngBounds();
    let any = false;
    for (const r of regions) {
      if (r.regionType === "radius" && r.center) {
        bounds.extend(r.center);
        any = true;
      } else if (r.geometry.type === "Polygon") {
        for (const [lng, lat] of r.geometry.coordinates[0]) {
          bounds.extend({ lat, lng });
          any = true;
        }
      }
    }
    if (any) map.fitBounds(bounds, 64);
  }, [regions.length, loadState]);

  // Geocode search via Places/Geocoding when query changes from parent trigger —
  // parent calls search; we expose geocode via effect on pendingPlace only.
  useEffect(() => {
    // no-op: search handled by parent calling geocodePlaces below via imperative export
  }, [searchQuery]);

  return (
    <div className="relative min-h-[360px] w-full overflow-hidden rounded-xl border border-ink/10 bg-[#e8eef5] md:min-h-[420px]">
      <div ref={containerRef} className="absolute inset-0 h-full w-full" />
      {loadState === "loading" ? (
        <div className="absolute inset-0 z-10 flex items-center justify-center bg-white/70 text-sm font-semibold">
          Loading Google Maps…
        </div>
      ) : null}
      {loadState === "error" ? (
        <div className="absolute inset-0 z-10 flex items-center justify-center bg-white/80 p-4 text-center text-sm text-danger">
          Maps unavailable. Check NEXT_PUBLIC_GOOGLE_MAPS_API_KEY, enable Maps JavaScript + Places,
          and set HTTP referrer restrictions.
        </div>
      ) : null}
      {pendingPlace && loadState === "ready" ? (
        <div className="absolute bottom-3 left-3 right-3 z-10 rounded-xl border border-signal/40 bg-white/95 p-3 text-sm shadow-sm md:left-auto md:right-3 md:w-80">
          <p className="font-semibold">{pendingPlace.name}</p>
          <p className="text-xs text-ink-mute">
            {pendingPlace.lat.toFixed(5)}, {pendingPlace.lng.toFixed(5)} — not added yet
          </p>
          <div className="mt-2 flex flex-wrap gap-2">
            <button
              type="button"
              className="btn-signal"
              onClick={() => {
                onAddRadius(
                  createRadiusRegion({
                    name: pendingPlace.name,
                    lat: pendingPlace.lat,
                    lng: pendingPlace.lng,
                    radiusKm: radiusForNew,
                    placeId: pendingPlace.placeId,
                    address: pendingPlace.address,
                  }),
                );
                onPendingPlace(null);
                mapRef.current?.panTo({ lat: pendingPlace.lat, lng: pendingPlace.lng });
              }}
            >
              Add {radiusForNew} km radius
            </button>
            <button type="button" className="btn-ghost" onClick={() => onPendingPlace(null)}>
              Dismiss
            </button>
          </div>
        </div>
      ) : null}
    </div>
  );
}

function waitForMapIdle(map: google.maps.Map): Promise<void> {
  return new Promise((resolve) => {
    google.maps.event.addListenerOnce(map, "idle", () => resolve());
  });
}

/** Terra Draw's Google adapter queries `div[style*="z-index: 3;"]` inside the map. */
async function waitForMapEventPane(map: google.maps.Map, timeoutMs: number): Promise<boolean> {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    const pane = map.getDiv().querySelector('div[style*="z-index: 3;"]');
    if (pane) return true;
    await new Promise((r) => setTimeout(r, 50));
  }
  return false;
}

/**
 * Geocode via Maps JavaScript Geocoder (browser / HTTP-referrer keys OK).
 * Do NOT use maps/api/geocode/json from the browser — Google rejects referrer-restricted keys there.
 */
export async function geocodeWithGoogle(
  apiKey: string,
  query: string,
): Promise<PendingPlace | null> {
  setOptions({
    key: apiKey,
    v: "weekly",
    libraries: ["places", "geometry"],
  });
  await importLibrary("maps");
  const geocoder = new google.maps.Geocoder();
  try {
    const { results } = await geocoder.geocode({ address: query });
    const r = results?.[0];
    if (!r?.geometry?.location) return null;
    const loc = r.geometry.location;
    const address = r.formatted_address || query;
    return {
      name: address.split(",")[0] || query,
      lat: loc.lat(),
      lng: loc.lng(),
      placeId: r.place_id,
      address,
    };
  } catch (e) {
    const msg = e instanceof Error ? e.message : String(e);
    if (/ZERO_RESULTS/i.test(msg)) return null;
    throw new Error(
      msg.replace(/^Error:\s*/i, "") ||
        "Location search failed. Check Maps JavaScript API enablement, billing, and HTTP referrer restrictions.",
    );
  }
}

