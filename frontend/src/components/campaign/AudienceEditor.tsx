"use client";

import { useEffect, useRef, useState } from "react";
import { MapPin, Plus, X } from "lucide-react";
import {
  geocodeWithGoogle,
  resolvePlaceIdWithGoogle,
  suggestPlacesWithGoogle,
  type PlaceSuggestion,
} from "@/components/audience/GoogleAudienceMap";
import { META_RADIUS_MAX_KM, META_RADIUS_MIN_KM, placeLabel } from "@/lib/audienceRegions";

/** One radius area as edited on the campaign page (radius in km, kept as text while typing). */
export type AreaDraft = { latitude: number; longitude: number; radius: string; label?: string };

export const AGE_MIN = 18;
export const AGE_MAX = 65;
const NEW_AREA_RADIUS_KM = "10";
const AGES = Array.from({ length: AGE_MAX - AGE_MIN + 1 }, (_, i) => AGE_MIN + i);

const coordKey = (a: { latitude: number; longitude: number }) =>
  `${a.latitude.toFixed(5)},${a.longitude.toFixed(5)}`;

/** Problem with the areas/age as entered, or "" when they can be saved. */
export function audienceProblem(areas: AreaDraft[], ageMin: string, ageMax: string): string {
  for (const a of areas) {
    const r = Number(a.radius);
    if (!Number.isFinite(r) || r < META_RADIUS_MIN_KM || r > META_RADIUS_MAX_KM) {
      return `Each area's radius must be ${META_RADIUS_MIN_KM}–${META_RADIUS_MAX_KM} km (Meta limit)`;
    }
  }
  if (Number(ageMin) > Number(ageMax)) return "Minimum age can't be above maximum age";
  return "";
}

export function AudienceEditor({
  areas,
  onAreasChange,
  ageMin,
  ageMax,
  onAgeChange,
  countries,
  ageLocked,
  disabledReason,
}: {
  areas: AreaDraft[];
  onAreasChange: (next: AreaDraft[]) => void;
  ageMin: string;
  ageMax: string;
  onAgeChange: (min: string, max: string) => void;
  countries: string[];
  ageLocked: boolean;
  /** Set when audience can't be edited at all (e.g. demo campaign). */
  disabledReason?: string;
}) {
  const mapsKey = process.env.NEXT_PUBLIC_GOOGLE_MAPS_API_KEY || "";
  const disabled = Boolean(disabledReason);
  const [labels, setLabels] = useState<Record<string, string>>({});
  const [search, setSearch] = useState("");
  const [suggestions, setSuggestions] = useState<PlaceSuggestion[]>([]);
  const [searchError, setSearchError] = useState("");
  const asked = useRef(new Set<string>());

  // Meta returns areas as coordinates only; look up a readable place name for each.
  useEffect(() => {
    if (!mapsKey) return;
    for (const a of areas) {
      const k = coordKey(a);
      if (a.label || asked.current.has(k)) continue;
      asked.current.add(k);
      void geocodeWithGoogle(mapsKey, `${a.latitude},${a.longitude}`)
        .then((p) => {
          if (p?.address || p?.name) {
            const short = (p.address || p.name).split(",").slice(0, 2).join(",").trim();
            setLabels((l) => ({ ...l, [k]: short }));
          }
        })
        .catch(() => undefined);
    }
  }, [areas, mapsKey]);

  useEffect(() => {
    const q = search.trim();
    if (!mapsKey || q.length < 2) {
      setSuggestions([]);
      return;
    }
    const t = window.setTimeout(() => {
      void suggestPlacesWithGoogle(mapsKey, q)
        .then((s) => setSuggestions(s.slice(0, 5)))
        .catch((e) => setSearchError(e instanceof Error ? e.message : "Place search failed"));
    }, 300);
    return () => window.clearTimeout(t);
  }, [search, mapsKey]);

  async function addPlace(item: PlaceSuggestion) {
    setSearchError("");
    setSuggestions([]);
    try {
      const place =
        (await resolvePlaceIdWithGoogle(mapsKey, item.placeId)) ||
        (await geocodeWithGoogle(mapsKey, item.description));
      if (!place) {
        setSearchError("Could not find that place on the map.");
        return;
      }
      const next: AreaDraft = {
        latitude: place.lat,
        longitude: place.lng,
        radius: NEW_AREA_RADIUS_KM,
        label: placeLabel(item.description, place.name),
      };
      if (areas.some((a) => coordKey(a) === coordKey(next))) {
        setSearchError("That place is already in the audience.");
        return;
      }
      onAreasChange([...areas, next]);
      setSearch("");
    } catch (e) {
      setSearchError(e instanceof Error ? e.message : "Place search failed");
    }
  }

  return (
    <div className="space-y-4">
      <div>
        <h3 className="text-sm font-semibold text-ink">Audience</h3>
        <p className="text-xs text-slate-mute">
          People who live in or recently visited these areas see the ad.
        </p>
        {disabledReason ? <p className="mt-1 text-xs font-semibold text-warn">{disabledReason}</p> : null}
      </div>

      <div>
        <p className="label">Areas</p>
        {areas.length === 0 ? (
          <p className="rounded-lg border border-dashed border-slate-line px-3 py-2.5 text-sm text-slate-mute">
            Whole country{countries.length ? ` (${countries.join(", ")})` : ""}. Add an area to target a city or
            neighbourhood instead.
          </p>
        ) : (
          <ul className="space-y-2">
            {areas.map((a, i) => {
              const k = coordKey(a);
              const name = a.label || labels[k] || `${a.latitude.toFixed(4)}, ${a.longitude.toFixed(4)}`;
              return (
                <li key={k} className="flex flex-wrap items-center gap-2 rounded-lg border border-slate-line bg-white px-3 py-2">
                  <MapPin size={15} className="shrink-0 text-electric" />
                  <a
                    className="min-w-0 flex-1 truncate text-sm font-medium text-ink hover:underline"
                    href={`https://www.google.com/maps?q=${a.latitude},${a.longitude}`}
                    target="_blank"
                    rel="noreferrer"
                    title="Open in Google Maps"
                  >
                    {name}
                  </a>
                  <label className="flex items-center gap-1.5 text-xs text-slate-mute">
                    <span className="sr-only">Radius for {name}</span>
                    <input
                      className="field w-20 py-1.5 text-right"
                      type="number"
                      inputMode="decimal"
                      min={META_RADIUS_MIN_KM}
                      max={META_RADIUS_MAX_KM}
                      step="0.5"
                      value={a.radius}
                      disabled={disabled}
                      onChange={(e) =>
                        onAreasChange(areas.map((x, j) => (j === i ? { ...x, radius: e.target.value } : x)))
                      }
                    />
                    km
                  </label>
                  <button
                    type="button"
                    className="rounded-md p-1.5 text-slate-mute hover:bg-danger-soft hover:text-danger disabled:opacity-40"
                    aria-label={`Remove ${name}`}
                    disabled={disabled}
                    onClick={() => onAreasChange(areas.filter((_, j) => j !== i))}
                  >
                    <X size={15} />
                  </button>
                </li>
              );
            })}
          </ul>
        )}

        {!disabled ? (
          mapsKey ? (
            <div className="relative mt-2">
              <Plus size={15} className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-slate-mute" />
              <input
                className="field pl-9"
                placeholder="Add an area — search a city, locality or landmark"
                value={search}
                onChange={(e) => setSearch(e.target.value)}
                autoComplete="off"
                aria-label="Add an area"
              />
              {suggestions.length ? (
                <ul className="absolute z-30 mt-1 w-full overflow-hidden rounded-xl border border-slate-line bg-white py-1 shadow-lg">
                  {suggestions.map((s) => (
                    <li key={s.placeId}>
                      <button
                        type="button"
                        className="block w-full truncate px-3 py-2 text-left text-sm hover:bg-electric-mist"
                        onClick={() => void addPlace(s)}
                      >
                        {s.description}
                      </button>
                    </li>
                  ))}
                </ul>
              ) : null}
            </div>
          ) : (
            <p className="mt-2 text-xs text-slate-mute">
              Place search needs NEXT_PUBLIC_GOOGLE_MAPS_API_KEY. You can still change radius or remove areas.
            </p>
          )
        ) : null}
        {searchError ? <p className="mt-1 text-xs text-danger">{searchError}</p> : null}
        <p className="mt-1.5 text-xs text-slate-mute">
          New areas start at {NEW_AREA_RADIUS_KM} km. Meta allows {META_RADIUS_MIN_KM}–{META_RADIUS_MAX_KM} km.
        </p>
      </div>

      <div>
        <p className="label">Age</p>
        <div className="flex items-center gap-2">
          <select
            className="field w-24"
            aria-label="Minimum age"
            value={ageMin}
            disabled={disabled || ageLocked}
            onChange={(e) => onAgeChange(e.target.value, ageMax)}
          >
            {AGES.map((a) => (
              <option key={a} value={a}>
                {a}
              </option>
            ))}
          </select>
          <span className="text-sm text-slate-mute">to</span>
          <select
            className="field w-24"
            aria-label="Maximum age"
            value={ageMax}
            disabled={disabled || ageLocked}
            onChange={(e) => onAgeChange(ageMin, e.target.value)}
          >
            {AGES.map((a) => (
              <option key={a} value={a}>
                {a === AGE_MAX ? "65+" : a}
              </option>
            ))}
          </select>
        </div>
        {ageLocked ? (
          <p className="mt-1.5 text-xs text-slate-mute">
            Locked at 18–65+: this campaign is a Housing ad, and Meta doesn&apos;t allow age targeting for housing.
          </p>
        ) : null}
      </div>
    </div>
  );
}
