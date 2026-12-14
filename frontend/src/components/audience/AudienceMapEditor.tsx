"use client";

import dynamic from "next/dynamic";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import clsx from "clsx";
import * as turf from "@turf/turf";
import {
  AudienceRegion,
  DEFAULT_RADIUS_KM,
  META_RADIUS_MAX_KM,
  META_RADIUS_MIN_KM,
  RadiusUnit,
  clampRadiusKm,
  createPolygonRegion,
  createRadiusRegion,
  displayRadius,
  duplicateRegion,
  findNearDuplicateRadius,
  placeLabel,
  radiusFromDisplay,
  unionCoverageKm2,
  validateRadiusKm,
} from "@/lib/audienceRegions";
import {
  geocodeWithGoogle,
  resolvePlaceIdWithGoogle,
  suggestPlacesWithGoogle,
  type GoogleAudienceMapHandle,
  type MapTool,
  type PlaceSuggestion,
} from "./GoogleAudienceMap";

const GoogleAudienceMap = dynamic(
  () => import("./GoogleAudienceMap").then((m) => m.GoogleAudienceMap),
  { ssr: false, loading: () => <div className="min-h-[420px] rounded-xl bg-mist/80 md:min-h-[560px]" /> },
);

type Props = {
  regions: AudienceRegion[];
  onChange: (regions: AudienceRegion[]) => void;
  defaultRadiusKm?: number;
  cityHint?: string;
  /** Optional autosave status from parent wizard */
  saveStatus?: "idle" | "saving" | "saved" | "error";
};

/**
 * Professional audience targeting workspace:
 * left controls · center map · right details
 */
export function AudienceMapEditor({
  regions,
  onChange,
  defaultRadiusKm = DEFAULT_RADIUS_KM,
  cityHint = "Pune",
  saveStatus = "idle",
}: Props) {
  const mapsKey = process.env.NEXT_PUBLIC_GOOGLE_MAPS_API_KEY || "";
  const mapRef = useRef<GoogleAudienceMapHandle | null>(null);
  const [search, setSearch] = useState("");
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [radiusForNew, setRadiusForNew] = useState(clampRadiusKm(defaultRadiusKm));
  const [radiusUnit, setRadiusUnit] = useState<RadiusUnit>("km");
  const [tool, setTool] = useState<MapTool>("select");
  const [polyDraft, setPolyDraft] = useState("");
  const [undoStack, setUndoStack] = useState<AudienceRegion[][]>([]);
  const [redoStack, setRedoStack] = useState<AudienceRegion[][]>([]);
  const [error, setError] = useState("");
  const [mapsReady, setMapsReady] = useState(false);
  const [pendingPlace, setPendingPlace] = useState<{
    name: string;
    lat: number;
    lng: number;
    placeId?: string;
    address?: string;
  } | null>(null);
  const [suggestions, setSuggestions] = useState<PlaceSuggestion[]>([]);
  const [suggestOpen, setSuggestOpen] = useState(false);
  const [searchLoading, setSearchLoading] = useState(false);
  const suggestSeq = useRef(0);

  const coverage = useMemo(() => {
    try {
      return turfUnionCoverageKm2(regions) ?? unionCoverageKm2(regions);
    } catch {
      return unionCoverageKm2(regions);
    }
  }, [regions]);

  const selected = regions.find((r) => r.id === selectedId) || null;

  const pushHistory = useCallback(
    (next: AudienceRegion[]) => {
      setUndoStack((s) => [...s.slice(-29), regions]);
      setRedoStack([]);
      onChange(next);
    },
    [onChange, regions],
  );

  /** Live map patches — no undo entry (drag/resize). */
  const patchRegion = useCallback(
    (id: string, patch: Partial<AudienceRegion>) => {
      onChange(
        regions.map((r) =>
          r.id === id ? { ...r, ...patch, updatedAt: new Date().toISOString() } : r,
        ),
      );
    },
    [onChange, regions],
  );

  function commitRegion(id: string, patch: Partial<AudienceRegion>) {
    pushHistory(
      regions.map((r) =>
        r.id === id ? { ...r, ...patch, updatedAt: new Date().toISOString() } : r,
      ),
    );
  }

  function undo() {
    setUndoStack((stack) => {
      if (!stack.length) return stack;
      const prev = stack[stack.length - 1];
      setRedoStack((r) => [...r, regions]);
      onChange(prev);
      return stack.slice(0, -1);
    });
  }

  function redo() {
    setRedoStack((stack) => {
      if (!stack.length) return stack;
      const next = stack[stack.length - 1];
      setUndoStack((u) => [...u, regions]);
      onChange(next);
      return stack.slice(0, -1);
    });
  }

  function removeRegion(id: string) {
    if (!confirm("Remove this targeting area?")) return;
    pushHistory(regions.filter((r) => r.id !== id));
    if (selectedId === id) setSelectedId(null);
  }

  function addRadiusRegion(region: AudienceRegion) {
    const dup = findNearDuplicateRadius(
      regions,
      region.center!.lat,
      region.center!.lng,
      region.placeId,
    );
    if (dup) {
      setError(`Similar location already added (“${dup.name}”). Select it to edit.`);
      setSelectedId(dup.id);
      setTool("select");
      return;
    }
    pushHistory([...regions, { ...region, radiusUnit }]);
    setSelectedId(region.id);
    setTool("select");
    setPendingPlace(null);
  }

  function addPolygonRegion(region: AudienceRegion) {
    pushHistory([...regions, region]);
    setSelectedId(region.id);
    setTool("select");
  }

  function duplicateSelected() {
    if (!selected) return;
    const copy = duplicateRegion(selected);
    if (copy.regionType === "radius" && copy.center) {
      copy.center = {
        lat: copy.center.lat + 0.01,
        lng: copy.center.lng + 0.01,
      };
      copy.geometry = {
        type: "Point",
        coordinates: [copy.center.lng, copy.center.lat],
      };
    }
    pushHistory([...regions, copy]);
    setSelectedId(copy.id);
  }

  useEffect(() => {
    if (!mapsKey) {
      setSuggestions([]);
      return;
    }
    const q = search.trim();
    if (q.length < 2) {
      setSuggestions([]);
      return;
    }
    const seq = ++suggestSeq.current;
    setSearchLoading(true);
    const timer = window.setTimeout(() => {
      void suggestPlacesWithGoogle(mapsKey, q)
        .then((items) => {
          if (seq !== suggestSeq.current) return;
          setSuggestions(items.slice(0, 7));
          setSuggestOpen(true);
          setSearchLoading(false);
        })
        .catch((e) => {
          if (seq !== suggestSeq.current) return;
          setSuggestions([]);
          setSearchLoading(false);
          setError(e instanceof Error ? e.message : "Places suggestions failed");
        });
    }, 280);
    return () => window.clearTimeout(timer);
  }, [search, mapsKey]);

  async function pickSuggestion(item: PlaceSuggestion) {
    setError("");
    setSuggestOpen(false);
    setSuggestions([]);
    setSearch(item.description);
    if (!mapsKey) return;
    try {
      const place =
        (await resolvePlaceIdWithGoogle(mapsKey, item.placeId)) ||
        (await geocodeWithGoogle(mapsKey, item.description));
      if (!place) {
        setError("Could not resolve that place.");
        return;
      }
      // Keep the name the user clicked ("Mohali"), not Google's official one
      // ("Sahibzada Ajit Singh Nagar") — this name appears in the ad copy.
      setPendingPlace({ ...place, name: placeLabel(item.description, place.name) });
      mapRef.current?.panTo(place.lat, place.lng, 12);
      setTool("radius");
    } catch (e) {
      setError(e instanceof Error ? e.message : "Place lookup failed");
    }
  }

  async function searchLocation() {
    setError("");
    setSuggestOpen(false);
    const q = search.trim();
    if (!q) return;
    if (mapsKey) {
      setSearchLoading(true);
      try {
        const place = await geocodeWithGoogle(mapsKey, q);
        setSearchLoading(false);
        if (!place) {
          setError("No results for that search.");
          return;
        }
        setPendingPlace({ ...place, name: placeLabel(q, place.name) });
        mapRef.current?.panTo(place.lat, place.lng, 12);
        setTool("radius");
      } catch (e) {
        setSearchLoading(false);
        setError(
          e instanceof Error
            ? e.message
            : "Location search failed. Check Maps API key, Places enablement, and billing.",
        );
      }
      return;
    }

    const catalog: Record<string, { lat: number; lng: number }> = {
      baner: { lat: 18.559, lng: 73.7867 },
      hinjawadi: { lat: 18.5912, lng: 73.7389 },
      wakad: { lat: 18.5975, lng: 73.7631 },
      aundh: { lat: 18.558, lng: 73.8077 },
      pashan: { lat: 18.5362, lng: 73.792 },
      pune: { lat: 18.5204, lng: 73.8567 },
      mohali: { lat: 30.7046, lng: 76.7179 },
    };
    const key = q.toLowerCase().split(/[\s,]+/)[0];
    const hit = catalog[key];
    if (hit) {
      setPendingPlace({ name: q, lat: hit.lat, lng: hit.lng });
      setTool("radius");
      return;
    }
    setError(
      "No Maps API key — try Baner, Hinjawadi, Wakad, Aundh, Mohali, or Pune.",
    );
  }

  function addPolygonFromText() {
    setError("");
    try {
      const pairs = polyDraft
        .split(/[;\n]+/)
        .map((l) => l.trim())
        .filter(Boolean)
        .map((line) => {
          const [a, b] = line.split(",").map((x) => Number(x.trim()));
          if (!Number.isFinite(a) || !Number.isFinite(b)) throw new Error(`Bad vertex: ${line}`);
          // accept lat,lng → GeoJSON lng,lat
          return [b, a] as [number, number];
        });
      if (pairs.length < 3) throw new Error("Need at least 3 vertices");
      const closed =
        pairs[0][0] === pairs[pairs.length - 1][0] && pairs[0][1] === pairs[pairs.length - 1][1]
          ? pairs
          : [...pairs, pairs[0]];
      addPolygonRegion(
        createPolygonRegion({
          name: `Custom area ${regions.filter((r) => r.regionType === "polygon").length + 1}`,
          coordinates: closed,
        }),
      );
      setPolyDraft("");
      setTool("select");
    } catch (e) {
      setError(e instanceof Error ? e.message : "Invalid polygon");
    }
  }

  function clearAll() {
    if (!regions.length) return;
    if (!confirm("Clear all audience regions?")) return;
    pushHistory([]);
    setSelectedId(null);
  }

  function confirmPendingRadius() {
    if (!pendingPlace) return;
    addRadiusRegion(
      createRadiusRegion({
        name: pendingPlace.name,
        lat: pendingPlace.lat,
        lng: pendingPlace.lng,
        radiusKm: radiusForNew,
        radiusUnit,
        placeId: pendingPlace.placeId,
        address: pendingPlace.address,
      }),
    );
  }

  const saveLabel =
    saveStatus === "saving"
      ? "Saving…"
      : saveStatus === "saved"
        ? "Draft saved"
        : saveStatus === "error"
          ? "Save failed"
          : null;

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="text-sm text-ink-mute">
          Search places, add independent radii, or draw polygons. Meta publish uses radius locations
          only — polygons stay in LeadOrbit unless you approve conversion on Review.
        </p>
        {saveLabel ? (
          <span
            className={clsx(
              "rounded-full px-3 py-1 text-xs font-semibold",
              saveStatus === "error" ? "bg-danger/10 text-danger" : "bg-mist text-ink-mute",
            )}
          >
            {saveLabel}
          </span>
        ) : null}
      </div>

      {error ? (
        <p className="rounded-xl border border-danger/30 bg-danger/5 px-3 py-2 text-sm text-danger">
          {error}
        </p>
      ) : null}

      <div className="grid gap-4 xl:grid-cols-[260px_minmax(0,1fr)_240px] 2xl:grid-cols-[280px_minmax(0,1fr)_260px]">
        {/* Left: tools + search + list */}
        <aside className="panel flex flex-col gap-3 p-4">
          <p className="label">Targeting tools</p>
          <div className="grid grid-cols-2 gap-2">
            {(
              [
                ["select", "Select"],
                ["radius", "Add radius"],
                ["polygon", "Draw polygon"],
              ] as const
            ).map(([id, label]) => (
              <button
                key={id}
                type="button"
                className={clsx(
                  "rounded-lg border px-2 py-2 text-xs font-semibold",
                  tool === id
                    ? "border-signal bg-signal/10 text-signal-dim"
                    : "border-ink/10 text-ink hover:border-signal/40",
                )}
                onClick={() => {
                  setTool(id);
                  setError("");
                }}
              >
                {label}
              </button>
            ))}
            <button
              type="button"
              className="rounded-lg border border-ink/10 px-2 py-2 text-xs font-semibold hover:border-signal/40"
              onClick={() => mapRef.current?.fitAll()}
              disabled={!regions.length}
            >
              Fit all
            </button>
          </div>

          <div className="relative">
            <label className="label" htmlFor="audience-search">
              Search locations
            </label>
            <input
              id="audience-search"
              className="field w-full"
              placeholder="City, locality, address…"
              value={search}
              onChange={(e) => {
                setSearch(e.target.value);
                setSuggestOpen(true);
                setError("");
              }}
              onFocus={() => suggestions.length && setSuggestOpen(true)}
              onBlur={() => window.setTimeout(() => setSuggestOpen(false), 150)}
              onKeyDown={(e) => {
                if (e.key === "Enter") {
                  e.preventDefault();
                  void searchLocation();
                }
                if (e.key === "Escape") setSuggestOpen(false);
              }}
              autoComplete="off"
            />
            {searchLoading ? (
              <p className="mt-1 text-[11px] text-ink-mute">Searching…</p>
            ) : null}
            {suggestOpen && suggestions.length > 0 ? (
              <ul className="absolute z-30 mt-1 max-h-56 w-full overflow-auto rounded-xl border border-ink/10 bg-white py-1 shadow-lg">
                {suggestions.map((s) => (
                  <li key={s.placeId}>
                    <button
                      type="button"
                      className="block w-full px-3 py-2 text-left text-sm hover:bg-mist/80"
                      onMouseDown={(e) => e.preventDefault()}
                      onClick={() => void pickSuggestion(s)}
                    >
                      {s.description}
                    </button>
                  </li>
                ))}
              </ul>
            ) : null}
            {suggestOpen && !searchLoading && search.trim().length >= 2 && suggestions.length === 0 ? (
              <p className="mt-1 text-[11px] text-ink-mute">No suggestions</p>
            ) : null}
          </div>
          <button type="button" className="btn-ghost w-full" onClick={() => void searchLocation()}>
            Search
          </button>

          <div>
            <label className="label" htmlFor="radius-new">
              Default radius
            </label>
            <div className="flex items-center gap-2">
              <input
                id="radius-new"
                type="range"
                min={META_RADIUS_MIN_KM}
                max={META_RADIUS_MAX_KM}
                value={radiusForNew}
                onChange={(e) => setRadiusForNew(Number(e.target.value))}
                className="w-full accent-signal"
              />
            </div>
            <div className="mt-2 flex items-center gap-2">
              <input
                type="number"
                className="field w-20"
                min={META_RADIUS_MIN_KM}
                max={META_RADIUS_MAX_KM}
                step={0.1}
                value={displayRadius(radiusForNew, radiusUnit)}
                onChange={(e) =>
                  setRadiusForNew(radiusFromDisplay(Number(e.target.value) || 1, radiusUnit))
                }
              />
              <select
                className="field w-20"
                value={radiusUnit}
                onChange={(e) => setRadiusUnit(e.target.value as RadiusUnit)}
              >
                <option value="km">km</option>
                <option value="mi">mi</option>
              </select>
            </div>
            <p className="mt-1 text-[11px] text-ink-mute">
              Meta allows {META_RADIUS_MIN_KM}–{META_RADIUS_MAX_KM} km
            </p>
          </div>

          {pendingPlace ? (
            <div className="rounded-xl border border-signal/30 bg-signal/5 p-3 text-sm">
              <p className="font-semibold">{pendingPlace.name}</p>
              <p className="text-xs text-ink-mute">
                {pendingPlace.lat.toFixed(5)}, {pendingPlace.lng.toFixed(5)}
              </p>
              <button type="button" className="btn-signal mt-2 w-full" onClick={confirmPendingRadius}>
                Add {displayRadius(radiusForNew, radiusUnit)} {radiusUnit} radius
              </button>
              <button
                type="button"
                className="btn-ghost mt-1 w-full"
                onClick={() => setPendingPlace(null)}
              >
                Clear pin
              </button>
            </div>
          ) : null}

          <div className="flex flex-wrap gap-2">
            <button type="button" className="btn-ghost" onClick={undo} disabled={!undoStack.length}>
              Undo
            </button>
            <button type="button" className="btn-ghost" onClick={redo} disabled={!redoStack.length}>
              Redo
            </button>
            <button
              type="button"
              className="btn-ghost"
              onClick={clearAll}
              disabled={!regions.length}
            >
              Clear
            </button>
          </div>

          <div className="min-h-0 flex-1">
            <p className="label mb-2">Selected areas ({regions.length})</p>
            <ul className="max-h-56 space-y-2 overflow-y-auto">
              {regions.length === 0 ? (
                <li className="text-sm text-ink-mute">
                  Search a place, then add a radius — or draw a polygon.
                </li>
              ) : (
                regions.map((r) => (
                  <li
                    key={r.id}
                    className={clsx(
                      "rounded-lg border px-3 py-2 text-sm",
                      selectedId === r.id ? "border-signal bg-mist/80" : "border-ink/10",
                    )}
                  >
                    <button
                      type="button"
                      className="w-full text-left"
                      onClick={() => {
                        setSelectedId(r.id);
                        setTool("select");
                        if (r.center) mapRef.current?.panTo(r.center.lat, r.center.lng, 11);
                      }}
                    >
                      <span className="font-semibold">{r.name}</span>
                      <span className="block text-xs text-ink-mute">
                        {r.regionType === "radius"
                          ? `${displayRadius(r.radiusKm || DEFAULT_RADIUS_KM, r.radiusUnit || radiusUnit)} ${r.radiusUnit || radiusUnit} · Radius`
                          : "Polygon · LeadOrbit only"}
                      </span>
                    </button>
                  </li>
                ))
              )}
            </ul>
          </div>

          <p className="rounded-lg bg-mist/80 px-3 py-2 text-xs font-semibold text-ink">
            ~{coverage} km² combined geometric coverage
          </p>
        </aside>

        {/* Center: map */}
        <div className="min-w-0">
          {mapsKey ? (
            <GoogleAudienceMap
              ref={(h) => {
                mapRef.current = h;
              }}
              apiKey={mapsKey}
              regions={regions}
              selectedId={selectedId}
              radiusForNew={radiusForNew}
              tool={tool}
              cityHint={cityHint}
              onSelect={setSelectedId}
              onAddRadius={addRadiusRegion}
              onPatchRegion={patchRegion}
              onAddPolygon={addPolygonRegion}
              onError={setError}
              onMapReady={setMapsReady}
              onToolChange={setTool}
              pendingPlace={pendingPlace}
              onPendingPlace={setPendingPlace}
            />
          ) : (
            <FallbackSchematicMap
              regions={regions}
              selectedId={selectedId}
              cityHint={cityHint}
              onSelect={setSelectedId}
            />
          )}
          {mapsKey && mapsReady ? (
            <p className="mt-2 text-[11px] text-ink-mute">
              Google Maps active · Circles are native overlays · Polygons via Terra Draw
            </p>
          ) : null}
          {tool === "polygon" && !mapsKey ? (
            <div className="panel mt-3 space-y-3 p-4">
              <p className="font-semibold">Draw custom area (no Maps key)</p>
              <textarea
                className="field min-h-[100px] font-mono text-xs"
                placeholder={"18.55,73.80\n18.56,73.82\n18.58,73.81"}
                value={polyDraft}
                onChange={(e) => setPolyDraft(e.target.value)}
              />
              <div className="flex gap-2">
                <button type="button" className="btn-signal" onClick={addPolygonFromText}>
                  Save polygon
                </button>
                <button type="button" className="btn-ghost" onClick={() => setTool("select")}>
                  Cancel
                </button>
              </div>
            </div>
          ) : null}
          {tool === "polygon" && mapsKey ? (
            <p className="mt-2 text-sm text-ink-mute">
              Click the map to place vertices. Finish the ring to save. Press Esc to cancel drawing.
            </p>
          ) : null}
          {tool === "radius" ? (
            <p className="mt-2 text-sm text-ink-mute">
              Click the map to drop a pin, or search a place — then add a radius.
            </p>
          ) : null}
        </div>

        {/* Right: details */}
        <aside className="panel flex flex-col gap-3 p-4">
          <p className="label">Selection details</p>
          {!selected ? (
            <p className="text-sm text-ink-mute">
              Select a circle or polygon on the map or from the list to edit it.
            </p>
          ) : (
            <>
              <div>
                <label className="label" htmlFor="region-name">
                  Display name
                </label>
                <input
                  id="region-name"
                  className="field w-full"
                  value={selected.name}
                  onChange={(e) => commitRegion(selected.id, { name: e.target.value })}
                />
              </div>
              {selected.regionType === "radius" && selected.center ? (
                <>
                  <div className="grid grid-cols-2 gap-2 text-xs">
                    <div>
                      <p className="label">Latitude</p>
                      <p className="font-mono font-semibold">{selected.center.lat.toFixed(6)}</p>
                    </div>
                    <div>
                      <p className="label">Longitude</p>
                      <p className="font-mono font-semibold">{selected.center.lng.toFixed(6)}</p>
                    </div>
                  </div>
                  {selected.placeId ? (
                    <p className="truncate text-[11px] text-ink-mute">Place ID: {selected.placeId}</p>
                  ) : null}
                  <div>
                    <label className="label" htmlFor="radius-edit">
                      Radius
                    </label>
                    <div className="flex items-center gap-2">
                      <input
                        id="radius-edit"
                        type="range"
                        min={META_RADIUS_MIN_KM}
                        max={META_RADIUS_MAX_KM}
                        value={selected.radiusKm ?? DEFAULT_RADIUS_KM}
                        onChange={(e) => {
                          const km = Number(e.target.value);
                          const err = validateRadiusKm(km);
                          if (err) {
                            setError(err);
                            return;
                          }
                          commitRegion(selected.id, { radiusKm: km });
                        }}
                        className="w-full accent-signal"
                      />
                    </div>
                    <div className="mt-2 flex items-center gap-2">
                      <input
                        type="number"
                        className="field w-24"
                        min={META_RADIUS_MIN_KM}
                        max={META_RADIUS_MAX_KM}
                        step={0.1}
                        value={displayRadius(
                          selected.radiusKm ?? DEFAULT_RADIUS_KM,
                          selected.radiusUnit || radiusUnit,
                        )}
                        onChange={(e) => {
                          const km = radiusFromDisplay(
                            Number(e.target.value) || 1,
                            selected.radiusUnit || radiusUnit,
                          );
                          const err = validateRadiusKm(km);
                          if (err) {
                            setError(err);
                            return;
                          }
                          commitRegion(selected.id, { radiusKm: km });
                        }}
                      />
                      <select
                        className="field w-20"
                        value={selected.radiusUnit || radiusUnit}
                        onChange={(e) =>
                          commitRegion(selected.id, {
                            radiusUnit: e.target.value as RadiusUnit,
                          })
                        }
                      >
                        <option value="km">km</option>
                        <option value="mi">mi</option>
                      </select>
                    </div>
                    <p className="mt-1 text-[11px] text-ink-mute">
                      ~{Math.round(Math.PI * (selected.radiusKm || 0) ** 2)} km² individual area
                    </p>
                  </div>
                </>
              ) : (
                <p className="text-sm text-ink-mute">
                  Custom polygon stored as GeoJSON in LeadOrbit. Meta requires an approved radius
                  approximation before publish.
                </p>
              )}
              <div className="mt-auto flex flex-col gap-2">
                <button type="button" className="btn-ghost w-full" onClick={duplicateSelected}>
                  Duplicate
                </button>
                <button
                  type="button"
                  className="w-full rounded-lg border border-danger/40 px-3 py-2 text-sm font-semibold text-danger hover:bg-danger/5"
                  onClick={() => removeRegion(selected.id)}
                >
                  Delete
                </button>
              </div>
            </>
          )}
        </aside>
      </div>
    </div>
  );
}

function FallbackSchematicMap({
  regions,
  selectedId,
  cityHint,
  onSelect,
}: {
  regions: AudienceRegion[];
  selectedId: string | null;
  cityHint: string;
  onSelect: (id: string) => void;
}) {
  const anchors = regions.flatMap((r) => {
    if (r.regionType === "radius" && r.center) return [r.center];
    if (r.geometry.type === "Polygon") {
      return r.geometry.coordinates[0].map(([lng, lat]) => ({ lat, lng }));
    }
    return [];
  });
  const midLat =
    anchors.length > 0 ? anchors.reduce((s, a) => s + a.lat, 0) / anchors.length : 18.56;
  const midLng =
    anchors.length > 0 ? anchors.reduce((s, a) => s + a.lng, 0) / anchors.length : 73.78;
  const project = (lat: number, lng: number) => ({
    x: 400 + (lng - midLng) * 4200,
    y: 240 - (lat - midLat) * 4800,
  });

  return (
    <div className="relative min-h-[420px] overflow-hidden rounded-xl border border-ink/10 bg-[#e8eef5] md:min-h-[560px]">
      <div className="absolute inset-0 bg-[radial-gradient(circle_at_30%_40%,#c5d8f0,transparent_55%),linear-gradient(180deg,#dfeaf6,#cfdceb)]" />
      <div className="absolute left-4 top-4 z-10 rounded-lg bg-white/90 px-3 py-1.5 text-xs font-semibold shadow-sm">
        Map preview · {cityHint}
        <span className="ml-2 font-normal text-ink-mute">(schematic — add Maps API key for live tiles)</span>
      </div>
      <svg className="absolute inset-0 h-full w-full" viewBox="0 0 800 480" aria-hidden>
        {regions.map((r) => {
          if (r.regionType === "radius" && r.center && r.radiusKm) {
            const { x, y } = project(r.center.lat, r.center.lng);
            const rad = Math.min(110, Math.max(28, r.radiusKm * 9));
            const active = r.id === selectedId;
            return (
              <g key={r.id} onClick={() => onSelect(r.id)} className="cursor-pointer">
                <circle
                  cx={x}
                  cy={y}
                  r={rad}
                  fill={active ? "rgba(8,120,249,0.28)" : "rgba(8,120,249,0.16)"}
                  stroke={active ? "#172B4D" : "#0878F9"}
                  strokeWidth={active ? 3 : 2}
                />
                <text
                  x={x}
                  y={y + 4}
                  textAnchor="middle"
                  className="fill-slate-800 text-[11px] font-semibold"
                >
                  {r.name} ({r.radiusKm} km)
                </text>
              </g>
            );
          }
          if (r.regionType === "polygon" && r.geometry.type === "Polygon") {
            const pts = r.geometry.coordinates[0]
              .map(([lng, lat]) => {
                const p = project(lat, lng);
                return `${p.x},${p.y}`;
              })
              .join(" ");
            const active = r.id === selectedId;
            return (
              <g key={r.id} onClick={() => onSelect(r.id)} className="cursor-pointer">
                <polygon
                  points={pts}
                  fill={active ? "rgba(8,120,249,0.22)" : "rgba(8,120,249,0.1)"}
                  stroke={active ? "#172B4D" : "#0878F9"}
                  strokeWidth={2}
                  strokeDasharray="6 4"
                />
              </g>
            );
          }
          return null;
        })}
      </svg>
    </div>
  );
}

function turfUnionCoverageKm2(regions: AudienceRegion[]): number | null {
  if (!regions.length) return 0;
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const features: any[] = [];
  for (const r of regions) {
    if (r.regionType === "radius" && r.center && r.radiusKm) {
      features.push(
        turf.circle([r.center.lng, r.center.lat], r.radiusKm, {
          steps: 64,
          units: "kilometers",
        }),
      );
    } else if (r.geometry.type === "Polygon") {
      features.push(turf.polygon(r.geometry.coordinates));
    }
  }
  if (!features.length) return 0;
  let unioned = features[0];
  for (let i = 1; i < features.length; i++) {
    const next = turf.union(turf.featureCollection([unioned, features[i]]));
    if (next) unioned = next;
  }
  return Math.round(turf.area(unioned) / 1_000_000);
}
