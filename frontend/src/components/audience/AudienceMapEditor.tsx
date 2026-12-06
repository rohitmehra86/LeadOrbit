"use client";

import dynamic from "next/dynamic";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import clsx from "clsx";
import * as turf from "@turf/turf";
import {
  AudienceRegion,
  createPolygonRegion,
  createRadiusRegion,
  unionCoverageKm2,
} from "@/lib/audienceRegions";
import {
  geocodeWithGoogle,
  resolvePlaceIdWithGoogle,
  suggestPlacesWithGoogle,
  type PlaceSuggestion,
} from "./GoogleAudienceMap";

const GoogleAudienceMap = dynamic(
  () => import("./GoogleAudienceMap").then((m) => m.GoogleAudienceMap),
  { ssr: false, loading: () => <div className="min-h-[360px] rounded-xl bg-mist/80" /> },
);

type Props = {
  regions: AudienceRegion[];
  onChange: (regions: AudienceRegion[]) => void;
  defaultRadiusKm?: number;
  cityHint?: string;
};

export function AudienceMapEditor({
  regions,
  onChange,
  defaultRadiusKm = 5,
  cityHint = "Pune",
}: Props) {
  const mapsKey = process.env.NEXT_PUBLIC_GOOGLE_MAPS_API_KEY || "";
  const [search, setSearch] = useState("");
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [radiusForNew, setRadiusForNew] = useState(defaultRadiusKm);
  const [includeNearby, setIncludeNearby] = useState(true);
  const [drawMode, setDrawMode] = useState<"none" | "radius" | "polygon">("none");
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
  const suggestSeq = useRef(0);

  const coverage = useMemo(() => {
    try {
      return turfUnionCoverageKm2(regions) ?? unionCoverageKm2(regions);
    } catch {
      return unionCoverageKm2(regions);
    }
  }, [regions]);

  const pushHistory = useCallback(
    (next: AudienceRegion[]) => {
      setUndoStack((s) => [...s.slice(-29), regions]);
      setRedoStack([]);
      onChange(next);
    },
    [onChange, regions],
  );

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
    pushHistory(regions.filter((r) => r.id !== id));
    if (selectedId === id) setSelectedId(null);
  }

  function updateRegion(id: string, patch: Partial<AudienceRegion>) {
    pushHistory(
      regions.map((r) =>
        r.id === id ? { ...r, ...patch, updatedAt: new Date().toISOString() } : r,
      ),
    );
  }

  function addRadiusRegion(region: AudienceRegion) {
    pushHistory([...regions, region]);
    setSelectedId(region.id);
    setDrawMode("none");
  }

  function addPolygonRegion(region: AudienceRegion) {
    pushHistory([...regions, region]);
    setSelectedId(region.id);
    setDrawMode("none");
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
    const timer = window.setTimeout(() => {
      void suggestPlacesWithGoogle(mapsKey, q)
        .then((items) => {
          if (seq !== suggestSeq.current) return;
          setSuggestions(items.slice(0, 6));
          setSuggestOpen(true);
        })
        .catch(() => {
          if (seq !== suggestSeq.current) return;
          setSuggestions([]);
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
      setPendingPlace(place);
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
      try {
        const place = await geocodeWithGoogle(mapsKey, q);
        if (!place) {
          setError("No results for that search.");
          return;
        }
        setPendingPlace(place);
      } catch (e) {
        setError(
          e instanceof Error
            ? e.message
            : "Location search failed. Check Maps API key, Places/Geocoding enablement, and billing.",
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
    };
    const key = q.toLowerCase().split(/[\s,]+/)[0];
    const hit = catalog[key];
    if (hit) {
      setPendingPlace({ name: q, lat: hit.lat, lng: hit.lng });
      return;
    }
    setError(
      "No Maps API key — try Baner, Hinjawadi, Wakad, Aundh, or Pune. Set NEXT_PUBLIC_GOOGLE_MAPS_API_KEY for live Places search.",
    );
  }

  function addPolygonFromText() {
    setError("");
    try {
      const pairs = polyDraft
        .split(/[;\n]+/)
        .map((line) => line.trim())
        .filter(Boolean)
        .map((line) => {
          const [a, b] = line.split(/[,\s]+/).map(Number);
          if (Number.isNaN(a) || Number.isNaN(b)) throw new Error("Invalid coordinate pair");
          if (Math.abs(a) <= 90 && Math.abs(b) <= 180) return [b, a] as [number, number];
          return [a, b] as [number, number];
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

  const selected = regions.find((r) => r.id === selectedId) || null;

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center gap-2">
        <div className="relative min-w-[220px] flex-1">
          <input
            className="field w-full"
            placeholder="Search city, locality or address"
            value={search}
            onChange={(e) => {
              setSearch(e.target.value);
              setSuggestOpen(true);
            }}
            onFocus={() => {
              if (suggestions.length) setSuggestOpen(true);
            }}
            onBlur={() => {
              window.setTimeout(() => setSuggestOpen(false), 150);
            }}
            onKeyDown={(e) => {
              if (e.key === "Enter") {
                e.preventDefault();
                void searchLocation();
              }
              if (e.key === "Escape") setSuggestOpen(false);
            }}
            autoComplete="off"
          />
          {suggestOpen && suggestions.length > 0 ? (
            <ul className="absolute z-20 mt-1 max-h-64 w-full overflow-auto rounded-xl border border-ink/10 bg-white py-1 shadow-lg">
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
        </div>
        <button type="button" className="btn-ghost" onClick={() => void searchLocation()}>
          Search
        </button>
        <button
          type="button"
          className={clsx("btn-ghost", drawMode === "radius" && "ring-2 ring-signal")}
          onClick={() => setDrawMode(drawMode === "radius" ? "none" : "radius")}
        >
          Add radius
        </button>
        <button
          type="button"
          className={clsx("btn-ghost", drawMode === "polygon" && "ring-2 ring-signal")}
          onClick={() => setDrawMode(drawMode === "polygon" ? "none" : "polygon")}
        >
          Draw area
        </button>
        <button type="button" className="btn-ghost" onClick={undo} disabled={!undoStack.length}>
          Undo
        </button>
        <button type="button" className="btn-ghost" onClick={redo} disabled={!redoStack.length}>
          Redo
        </button>
        <button type="button" className="btn-ghost" onClick={clearAll} disabled={!regions.length}>
          Clear all
        </button>
      </div>

      {error ? <p className="text-sm text-danger">{error}</p> : null}
      {mapsKey && mapsReady ? (
        <p className="text-xs font-semibold text-signal-dim">
          Google Maps + Terra Draw active · circles are native overlays · polygons via Terra Draw
        </p>
      ) : null}
      {!mapsKey ? (
        <p className="text-xs text-ink-mute">
          Set <code>NEXT_PUBLIC_GOOGLE_MAPS_API_KEY</code> for live Maps/Places. Fallback panel remains
          fully editable for drafts.
        </p>
      ) : null}

      {!mapsKey && pendingPlace ? (
        <div className="rounded-xl border border-signal/40 bg-mist/60 p-4 text-sm">
          <p className="font-semibold">{pendingPlace.name}</p>
          <p className="text-ink-mute">
            {pendingPlace.lat.toFixed(5)}, {pendingPlace.lng.toFixed(5)} — not added yet
          </p>
          <div className="mt-3 flex flex-wrap gap-2">
            <button
              type="button"
              className="btn-signal"
              onClick={() => {
                addRadiusRegion(
                  createRadiusRegion({
                    name: pendingPlace.name,
                    lat: pendingPlace.lat,
                    lng: pendingPlace.lng,
                    radiusKm: radiusForNew,
                  }),
                );
                setPendingPlace(null);
              }}
            >
              Add {radiusForNew} km radius
            </button>
            <button type="button" className="btn-ghost" onClick={() => setPendingPlace(null)}>
              Dismiss
            </button>
          </div>
        </div>
      ) : null}

      <div className="grid gap-4 lg:grid-cols-[1fr_280px]">
        {mapsKey ? (
          <GoogleAudienceMap
            apiKey={mapsKey}
            regions={regions}
            selectedId={selectedId}
            radiusForNew={radiusForNew}
            drawMode={drawMode}
            cityHint={cityHint}
            onSelect={setSelectedId}
            onAddRadius={addRadiusRegion}
            onUpdateRegion={updateRegion}
            onAddPolygon={addPolygonRegion}
            onError={setError}
            onMapReady={setMapsReady}
            pendingPlace={pendingPlace}
            onPendingPlace={setPendingPlace}
            searchQuery={search}
          />
        ) : (
          <FallbackSchematicMap
            regions={regions}
            selectedId={selectedId}
            cityHint={cityHint}
            onSelect={setSelectedId}
          />
        )}

        <aside className="panel flex flex-col p-4">
          <p className="label mb-2">Selected regions</p>
          <ul className="max-h-64 space-y-2 overflow-y-auto">
            {regions.length === 0 ? (
              <li className="text-sm text-ink-mute">No areas yet. Search and add a radius.</li>
            ) : (
              regions.map((r) => (
                <li
                  key={r.id}
                  className={clsx(
                    "flex items-start justify-between gap-2 rounded-lg border px-3 py-2 text-sm",
                    selectedId === r.id ? "border-signal bg-mist/80" : "border-ink/10",
                  )}
                >
                  <button
                    type="button"
                    className="min-w-0 flex-1 text-left"
                    onClick={() => setSelectedId(r.id)}
                  >
                    <span className="font-semibold">{r.name}</span>
                    <span className="block text-xs text-ink-mute">
                      {r.regionType === "radius"
                        ? `${r.radiusKm} km · Radius`
                        : "Custom area · Polygon"}
                    </span>
                  </button>
                  <button
                    type="button"
                    className="text-xs font-semibold text-danger"
                    onClick={() => removeRegion(r.id)}
                    aria-label={`Delete ${r.name}`}
                  >
                    Delete
                  </button>
                </li>
              ))
            )}
          </ul>
          <button
            type="button"
            className="btn-ghost mt-3 w-full"
            onClick={() => {
              setSearch(cityHint);
              setDrawMode("radius");
            }}
          >
            + Add another region
          </button>
          <label className="mt-4 flex items-center justify-between gap-2 text-sm">
            <span>Include nearby areas</span>
            <input
              type="checkbox"
              checked={includeNearby}
              onChange={(e) => setIncludeNearby(e.target.checked)}
              className="accent-signal"
            />
          </label>
          <p className="mt-4 rounded-lg bg-mist/80 px-3 py-2 text-xs font-semibold text-ink">
            {regions.length} area{regions.length === 1 ? "" : "s"} selected · ~{coverage} km²
            combined coverage (Turf union)
          </p>
        </aside>
      </div>

      <div className="flex flex-wrap items-end gap-4 rounded-xl border border-ink/10 bg-white p-4">
        <div>
          <label className="label" htmlFor="radius-new">
            Radius (for new locations)
          </label>
          <div className="flex items-center gap-3">
            <input
              id="radius-new"
              type="range"
              min={1}
              max={50}
              value={radiusForNew}
              onChange={(e) => setRadiusForNew(Number(e.target.value))}
              className="w-40 accent-signal"
            />
            <span className="text-sm font-semibold">{radiusForNew} km</span>
          </div>
        </div>
        {selected?.regionType === "radius" ? (
          <div>
            <label className="label" htmlFor="radius-edit">
              Edit selected radius
            </label>
            <div className="flex items-center gap-2">
              <input
                id="radius-edit"
                type="number"
                min={1}
                max={80}
                className="field w-24"
                value={selected.radiusKm ?? 5}
                onChange={(e) =>
                  updateRegion(selected.id, { radiusKm: Number(e.target.value) || 1 })
                }
              />
              <span className="text-sm">km</span>
              <input
                className="field w-40"
                value={selected.name}
                onChange={(e) => updateRegion(selected.id, { name: e.target.value })}
                aria-label="Region name"
              />
            </div>
          </div>
        ) : null}
        <p className="max-w-sm text-xs text-ink-mute">
          Each region is independent. Overlaps are allowed. Polygons stay in LeadOrbit; Meta publish
          requires an approved radius conversion.
        </p>
      </div>

      {drawMode === "polygon" && !mapsKey ? (
        <div className="panel space-y-3 p-4">
          <p className="font-semibold">Draw custom area</p>
          <p className="text-sm text-ink-mute">
            Enter vertices as <code>lat,lng</code> per line (min 3). With Google Maps enabled, draw on
            the map with Terra Draw instead.
          </p>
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
            <button type="button" className="btn-ghost" onClick={() => setDrawMode("none")}>
              Cancel
            </button>
          </div>
        </div>
      ) : null}
      {drawMode === "polygon" && mapsKey ? (
        <p className="text-sm text-ink-mute">
          Click the map to place polygon vertices. Double-click or close the ring to finish. Use
          Select mode (exit Draw area) to edit vertices.
        </p>
      ) : null}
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
  return (
    <div className="relative min-h-[360px] overflow-hidden rounded-xl border border-ink/10 bg-[#e8eef5]">
      <div className="absolute inset-0 bg-[radial-gradient(circle_at_30%_40%,#c5d8f0,transparent_55%),linear-gradient(180deg,#dfeaf6,#cfdceb)]" />
      <div className="absolute left-4 top-4 rounded-lg bg-white/90 px-3 py-1.5 text-xs font-semibold shadow-sm">
        Map preview · {cityHint}
      </div>
      <svg className="absolute inset-0 h-full w-full" viewBox="0 0 800 480" aria-hidden>
        {regions.map((r) => {
          if (r.regionType === "radius" && r.center && r.radiusKm) {
            const x = 400 + (r.center.lng - 73.85) * 2800;
            const y = 240 - (r.center.lat - 18.52) * 3200;
            const rad = Math.min(120, r.radiusKm * 10);
            const active = r.id === selectedId;
            return (
              <g key={r.id} onClick={() => onSelect(r.id)} className="cursor-pointer">
                <circle
                  cx={x}
                  cy={y}
                  r={rad}
                  fill={active ? "rgba(37,99,235,0.28)" : "rgba(37,99,235,0.16)"}
                  stroke={active ? "#1d4ed8" : "#3b82f6"}
                  strokeWidth={active ? 3 : 2}
                />
                <text
                  x={x}
                  y={y}
                  textAnchor="middle"
                  className="fill-slate-800 text-[12px] font-semibold"
                >
                  {r.name} ({r.radiusKm} km)
                </text>
              </g>
            );
          }
          if (r.regionType === "polygon" && r.geometry.type === "Polygon") {
            const pts = r.geometry.coordinates[0]
              .map(([lng, lat]) => {
                const x = 400 + (lng - 73.85) * 2800;
                const y = 240 - (lat - 18.52) * 3200;
                return `${x},${y}`;
              })
              .join(" ");
            const active = r.id === selectedId;
            return (
              <g key={r.id} onClick={() => onSelect(r.id)} className="cursor-pointer">
                <polygon
                  points={pts}
                  fill={active ? "rgba(37,99,235,0.22)" : "rgba(37,99,235,0.1)"}
                  stroke={active ? "#1d4ed8" : "#2563eb"}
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
  let merged = features[0];
  for (let i = 1; i < features.length; i++) {
    const u = turf.union(turf.featureCollection([merged, features[i]]));
    if (u) merged = u;
  }
  return Math.round(turf.area(merged) / 1_000_000);
}
