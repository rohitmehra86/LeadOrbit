"use client";

import { useEffect, useImperativeHandle, useRef, useState, forwardRef } from "react";
import { importLibrary, setOptions } from "@googlemaps/js-api-loader";
import {
  TerraDraw,
  TerraDrawPolygonMode,
  TerraDrawSelectMode,
} from "terra-draw";
import { TerraDrawGoogleMapsAdapter } from "terra-draw-google-maps-adapter";
import {
  AudienceRegion,
  clampRadiusKm,
  createPolygonRegion,
  createRadiusRegion,
  validatePolygon,
} from "@/lib/audienceRegions";

export type MapTool = "select" | "radius" | "polygon";

type PendingPlace = { name: string; lat: number; lng: number; placeId?: string; address?: string };

type Props = {
  apiKey: string;
  regions: AudienceRegion[];
  selectedId: string | null;
  radiusForNew: number;
  tool: MapTool;
  cityHint: string;
  onSelect: (id: string | null) => void;
  onAddRadius: (region: AudienceRegion) => void;
  /** Live map edits — do not push undo history. */
  onPatchRegion: (id: string, patch: Partial<AudienceRegion>) => void;
  onAddPolygon: (region: AudienceRegion) => void;
  onError: (message: string) => void;
  onMapReady?: (ready: boolean) => void;
  onToolChange?: (tool: MapTool) => void;
  pendingPlace: PendingPlace | null;
  onPendingPlace: (place: PendingPlace | null) => void;
};

export type GoogleAudienceMapHandle = {
  fitAll: () => void;
  panTo: (lat: number, lng: number, zoom?: number) => void;
};

/**
 * Live Google Maps audience canvas:
 * - Native Circle overlays for independent radius regions
 * - Terra Draw Google adapter for polygon create/edit
 */
export const GoogleAudienceMap = forwardRef<GoogleAudienceMapHandle, Props>(
  function GoogleAudienceMap(
    {
      apiKey,
      regions,
      selectedId,
      radiusForNew,
      tool,
      cityHint,
      onSelect,
      onAddRadius,
      onPatchRegion,
      onAddPolygon,
      onError,
      onMapReady,
      onToolChange,
      pendingPlace,
      onPendingPlace,
    },
    ref,
  ) {
    const containerRef = useRef<HTMLDivElement>(null);
    const mapRef = useRef<google.maps.Map | null>(null);
    const circlesRef = useRef<Map<string, google.maps.Circle>>(new Map());
    const markersRef = useRef<Map<string, google.maps.Marker>>(new Map());
    const pendingMarkerRef = useRef<google.maps.Marker | null>(null);
    const drawRef = useRef<TerraDraw | null>(null);
    const regionsRef = useRef(regions);
    const toolRef = useRef(tool);
    const radiusForNewRef = useRef(radiusForNew);
    const [loadState, setLoadState] = useState<"loading" | "ready" | "error">("loading");
    const suppressCircleSync = useRef(false);

    regionsRef.current = regions;
    toolRef.current = tool;
    radiusForNewRef.current = radiusForNew;

    useImperativeHandle(ref, () => ({
      fitAll: () => fitMapToRegions(mapRef.current, regionsRef.current, circlesRef.current),
      panTo: (lat, lng, zoom = 12) => {
        mapRef.current?.panTo({ lat, lng });
        if (zoom) mapRef.current?.setZoom(zoom);
      },
    }));

    useEffect(() => {
      let cancelled = false;
      let draw: TerraDraw | null = null;
      const circles = circlesRef.current;
      const markers = markersRef.current;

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
          try {
            await importLibrary("geometry");
          } catch {
            /* optional */
          }
          if (cancelled || !containerRef.current) return;

          const map = new Map(containerRef.current, {
            center: { lat: 18.5204, lng: 73.8567 },
            zoom: 11,
            mapTypeControl: false,
            streetViewControl: false,
            fullscreenControl: true,
            gestureHandling: "greedy",
            clickableIcons: false,
            styles: [
              { featureType: "poi", stylers: [{ visibility: "off" }] },
              { featureType: "transit", stylers: [{ visibility: "off" }] },
            ],
          });
          mapRef.current = map;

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
                  new TerraDrawPolygonMode({ pointerDistance: 24 }),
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
                  onToolChange?.("select");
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
                  onPatchRegion(regionId, {
                    geometry: { type: "Polygon", coordinates: [ring] },
                  });
                }
              });
            } catch (drawErr) {
              onError(
                drawErr instanceof Error
                  ? `Polygon draw unavailable: ${drawErr.message}`
                  : "Polygon draw unavailable — radius targeting still works.",
              );
            }
          }

          map.addListener("click", (e: google.maps.MapMouseEvent) => {
            const mode = toolRef.current;
            if (drawRef.current?.getMode() === "polygon") return;
            if (mode === "radius" && e.latLng) {
              onPendingPlace({
                name: cityHint || "Selected point",
                lat: e.latLng.lat(),
                lng: e.latLng.lng(),
              });
              return;
            }
            if (mode === "select") {
              onSelect(null);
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
        circles.forEach((c) => c.setMap(null));
        circles.clear();
        markers.forEach((m) => m.setMap(null));
        markers.clear();
        pendingMarkerRef.current?.setMap(null);
        pendingMarkerRef.current = null;
        mapRef.current = null;
        onMapReady?.(false);
      };
      // eslint-disable-next-line react-hooks/exhaustive-deps -- boot once per apiKey
    }, [apiKey]);

    // Escape cancels drawing
    useEffect(() => {
      function onKey(e: KeyboardEvent) {
        if (e.key !== "Escape") return;
        if (toolRef.current === "polygon") {
          try {
            drawRef.current?.setMode("select");
          } catch {
            /* ignore */
          }
          onToolChange?.("select");
        } else if (toolRef.current === "radius") {
          onToolChange?.("select");
          onPendingPlace(null);
        } else {
          onSelect(null);
        }
      }
      window.addEventListener("keydown", onKey);
      return () => window.removeEventListener("keydown", onKey);
    }, [onToolChange, onPendingPlace, onSelect]);

    // Sync Terra Draw mode from tool
    useEffect(() => {
      const draw = drawRef.current;
      if (!draw || loadState !== "ready") return;
      if (tool === "polygon") {
        draw.setMode("polygon");
      } else {
        draw.setMode("select");
      }
      const map = mapRef.current;
      if (map) {
        map.setOptions({
          draggableCursor: tool === "radius" ? "crosshair" : tool === "polygon" ? "crosshair" : "",
        });
      }
    }, [tool, loadState]);

    // Pending place marker
    useEffect(() => {
      const map = mapRef.current;
      if (!map || loadState !== "ready" || !window.google) return;
      if (!pendingPlace) {
        pendingMarkerRef.current?.setMap(null);
        pendingMarkerRef.current = null;
        return;
      }
      if (!pendingMarkerRef.current) {
        pendingMarkerRef.current = new google.maps.Marker({
          map,
          position: { lat: pendingPlace.lat, lng: pendingPlace.lng },
          title: pendingPlace.name,
          animation: google.maps.Animation.DROP,
        });
      } else {
        pendingMarkerRef.current.setPosition({ lat: pendingPlace.lat, lng: pendingPlace.lng });
        pendingMarkerRef.current.setTitle(pendingPlace.name);
        pendingMarkerRef.current.setMap(map);
      }
      map.panTo({ lat: pendingPlace.lat, lng: pendingPlace.lng });
    }, [pendingPlace, loadState]);

    // Sync circles + center markers + terra polygons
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
        let marker = markersRef.current.get(r.id);
        if (!circle) {
          let ignoreProgrammatic = true;
          circle = new g.maps.Circle({
            map,
            center: r.center,
            radius: Math.max(100, r.radiusKm * 1000),
            editable: true,
            draggable: true,
            visible: true,
            clickable: true,
            fillColor: "#0878F9",
            fillOpacity: r.id === selectedId ? 0.28 : 0.16,
            strokeColor: r.id === selectedId ? "#172B4D" : "#0878F9",
            strokeOpacity: 0.95,
            strokeWeight: r.id === selectedId ? 3 : 2,
            zIndex: 10,
          });
          const regionId = r.id;
          circle.addListener("click", (e: google.maps.MapMouseEvent) => {
            e.stop?.();
            onSelect(regionId);
          });
          circle.addListener("center_changed", () => {
            if (ignoreProgrammatic || suppressCircleSync.current) return;
            const c = circle!.getCenter();
            if (!c) return;
            suppressCircleSync.current = true;
            onPatchRegion(regionId, {
              center: { lat: c.lat(), lng: c.lng() },
              geometry: { type: "Point", coordinates: [c.lng(), c.lat()] },
            });
            markersRef.current.get(regionId)?.setPosition(c);
            window.setTimeout(() => {
              suppressCircleSync.current = false;
            }, 0);
          });
          circle.addListener("radius_changed", () => {
            if (ignoreProgrammatic || suppressCircleSync.current) return;
            const meters = circle!.getRadius();
            const km = clampRadiusKm(Math.round((meters / 1000) * 10) / 10);
            suppressCircleSync.current = true;
            // Snap overlay back into Meta-supported bounds when the handle is dragged past limits.
            const wantMeters = km * 1000;
            if (Math.abs(meters - wantMeters) > 5) {
              circle!.setRadius(wantMeters);
            }
            onPatchRegion(regionId, { radiusKm: km });
            window.setTimeout(() => {
              suppressCircleSync.current = false;
            }, 0);
          });
          circlesRef.current.set(r.id, circle);
          marker = new g.maps.Marker({
            map,
            position: r.center,
            title: r.name,
            clickable: true,
            zIndex: 11,
          });
          marker.addListener("click", () => onSelect(regionId));
          markersRef.current.set(r.id, marker);
          window.setTimeout(() => {
            ignoreProgrammatic = false;
          }, 200);
        } else {
          circle.setMap(map);
          circle.setVisible(true);
          const c = circle.getCenter();
          if (
            !c ||
            Math.abs(c.lat() - r.center.lat) > 1e-6 ||
            Math.abs(c.lng() - r.center.lng) > 1e-6
          ) {
            circle.setCenter(r.center);
          }
          const want = Math.max(100, r.radiusKm * 1000);
          if (Math.abs(circle.getRadius() - want) > 5) {
            circle.setRadius(want);
          }
          circle.setOptions({
            fillOpacity: r.id === selectedId ? 0.28 : 0.16,
            strokeColor: r.id === selectedId ? "#172B4D" : "#0878F9",
            strokeOpacity: 0.95,
            strokeWeight: r.id === selectedId ? 3 : 2,
            editable: true,
            zIndex: 10,
          });
          if (!marker) {
            marker = new g.maps.Marker({
              map,
              position: r.center,
              title: r.name,
              zIndex: 11,
            });
            marker.addListener("click", () => onSelect(r.id));
            markersRef.current.set(r.id, marker);
          } else {
            marker.setMap(map);
            marker.setPosition(r.center);
            marker.setTitle(r.name);
          }
        }
      }
      for (const [id, circle] of circlesRef.current) {
        if (!seen.has(id)) {
          circle.setMap(null);
          circlesRef.current.delete(id);
          markersRef.current.get(id)?.setMap(null);
          markersRef.current.delete(id);
        }
      }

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
                properties: { mode: "polygon", leadorbitId: r.id },
              },
            ]);
          } catch {
            /* ignore */
          }
        }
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
    }, [regions, selectedId, loadState, onSelect, onPatchRegion]);

    // Fit bounds only when the set of region IDs changes — not on every drag/resize patch.
    const regionIdsKey = regions
      .map((r) => r.id)
      .sort()
      .join("|");
    useEffect(() => {
      if (loadState !== "ready") return;
      fitMapToRegions(mapRef.current, regionsRef.current, circlesRef.current);
    }, [regionIdsKey, loadState]);

    return (
      <div className="relative min-h-[420px] w-full overflow-hidden rounded-xl border border-ink/10 bg-[#e8eef5] md:min-h-[560px]">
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
            <p className="font-semibold text-ink">{pendingPlace.name}</p>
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
                  onToolChange?.("select");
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
        {loadState === "ready" ? (
          <p className="pointer-events-none absolute left-3 top-3 z-10 rounded-lg bg-white/90 px-2 py-1 text-[11px] font-semibold text-ink-mute shadow-sm">
            Tool: {tool === "select" ? "Select" : tool === "radius" ? "Add radius" : "Draw polygon"}{" "}
            · Esc to cancel
          </p>
        ) : null}
      </div>
    );
  },
);

function fitMapToRegions(
  map: google.maps.Map | null,
  regions: AudienceRegion[],
  circles: Map<string, google.maps.Circle>,
) {
  if (!map || !window.google || !regions.length) return;
  const bounds = new google.maps.LatLngBounds();
  let any = false;
  for (const r of regions) {
    if (r.regionType === "radius" && r.center && r.radiusKm) {
      extendBoundsWithRadius(bounds, r.center, r.radiusKm);
      const cb = circles.get(r.id)?.getBounds?.();
      if (cb) bounds.union(cb);
      any = true;
    } else if (r.geometry.type === "Polygon") {
      for (const [lng, lat] of r.geometry.coordinates[0]) {
        bounds.extend({ lat, lng });
        any = true;
      }
    }
  }
  if (any && !bounds.isEmpty()) map.fitBounds(bounds, 56);
}

function waitForMapIdle(map: google.maps.Map): Promise<void> {
  return new Promise((resolve) => {
    google.maps.event.addListenerOnce(map, "idle", () => resolve());
  });
}

async function waitForMapEventPane(map: google.maps.Map, timeoutMs: number): Promise<boolean> {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    const pane = map.getDiv().querySelector('div[style*="z-index: 3;"]');
    if (pane) return true;
    await new Promise((r) => setTimeout(r, 50));
  }
  return false;
}

function extendBoundsWithRadius(
  bounds: google.maps.LatLngBounds,
  center: { lat: number; lng: number },
  radiusKm: number,
) {
  const spherical = google.maps.geometry?.spherical;
  if (spherical) {
    const c = new google.maps.LatLng(center.lat, center.lng);
    const meters = radiusKm * 1000;
    for (const heading of [0, 90, 180, 270]) {
      bounds.extend(spherical.computeOffset(c, meters, heading));
    }
    return;
  }
  const dLat = radiusKm / 111;
  const cos = Math.cos((center.lat * Math.PI) / 180) || 1;
  const dLng = radiusKm / (111 * cos);
  bounds.extend({ lat: center.lat + dLat, lng: center.lng });
  bounds.extend({ lat: center.lat - dLat, lng: center.lng });
  bounds.extend({ lat: center.lat, lng: center.lng + dLng });
  bounds.extend({ lat: center.lat, lng: center.lng - dLng });
}

async function ensureMapsLibs(apiKey: string) {
  setOptions({
    key: apiKey,
    v: "weekly",
    libraries: ["places", "geometry"],
  });
  await importLibrary("maps");
  await importLibrary("places");
  try {
    await importLibrary("geometry");
  } catch {
    /* optional */
  }
}

export type PlaceSuggestion = { description: string; placeId: string };

/** Prefer Places AutocompleteService (works with browser referrer keys). */
export async function suggestPlacesWithGoogle(
  apiKey: string,
  input: string,
): Promise<PlaceSuggestion[]> {
  const q = input.trim();
  if (q.length < 2) return [];
  await ensureMapsLibs(apiKey);

  // Places API (New) AutocompleteSuggestion when available
  const placesLib = google.maps.places as typeof google.maps.places & {
    AutocompleteSuggestion?: {
      fetchAutocompleteSuggestions: (req: {
        input: string;
        includedRegionCodes?: string[];
      }) => Promise<{
        suggestions: Array<{
          placePrediction?: { text?: { text?: string }; placeId?: string };
        }>;
      }>;
    };
  };
  if (placesLib.AutocompleteSuggestion?.fetchAutocompleteSuggestions) {
    try {
      const { suggestions } = await placesLib.AutocompleteSuggestion.fetchAutocompleteSuggestions({
        input: q,
        includedRegionCodes: ["in"],
      });
      return suggestions
        .map((s) => ({
          description: s.placePrediction?.text?.text || "",
          placeId: s.placePrediction?.placeId || "",
        }))
        .filter((s) => s.placeId && s.description);
    } catch {
      /* fall through to classic */
    }
  }

  const service = new google.maps.places.AutocompleteService();
  return new Promise((resolve, reject) => {
    service.getPlacePredictions(
      { input: q, componentRestrictions: { country: ["in"] } },
      (predictions, status) => {
        if (
          status === google.maps.places.PlacesServiceStatus.ZERO_RESULTS ||
          status === google.maps.places.PlacesServiceStatus.OK
        ) {
          resolve(
            (predictions || [])
              .map((p) => ({
                description: p.description,
                placeId: p.place_id || "",
              }))
              .filter((p) => p.placeId),
          );
          return;
        }
        reject(new Error(`Places autocomplete failed (${status})`));
      },
    );
  });
}

export async function resolvePlaceIdWithGoogle(
  apiKey: string,
  placeId: string,
): Promise<PendingPlace | null> {
  await ensureMapsLibs(apiKey);
  const geocoder = new google.maps.Geocoder();
  try {
    const { results } = await geocoder.geocode({ placeId });
    const r = results?.[0];
    if (!r?.geometry?.location) return null;
    const loc = r.geometry.location;
    const address = r.formatted_address || placeId;
    return {
      name: address.split(",")[0] || address,
      lat: loc.lat(),
      lng: loc.lng(),
      placeId: r.place_id || placeId,
      address,
    };
  } catch {
    return null;
  }
}

export async function geocodeWithGoogle(
  apiKey: string,
  query: string,
): Promise<PendingPlace | null> {
  await ensureMapsLibs(apiKey);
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
