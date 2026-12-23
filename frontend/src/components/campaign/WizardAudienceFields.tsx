"use client";

import { useEffect, useState } from "react";
import { api, ApiError } from "@/lib/api";
import {
  AUDIENCE_AGE_MAX,
  AUDIENCE_AGE_MIN,
  AUDIENCE_GENDERS,
  DETAILED_TARGETING_NOTE,
  HOUSING_TARGETING_NOTE,
  INCOME_BRACKETS,
  type AudienceDemographics,
  type AudienceGender,
  type DetailedInterest,
  type IncomeBracket,
  normalizeAudienceDemographics,
  normalizeDetailedTargeting,
} from "@/lib/audienceTargeting";

const AGES = Array.from({ length: AUDIENCE_AGE_MAX - AUDIENCE_AGE_MIN + 1 }, (_, i) => AUDIENCE_AGE_MIN + i);

export function WizardAudienceFields({
  value,
  onChange,
  orgId,
  token,
}: {
  value: AudienceDemographics;
  onChange: (next: AudienceDemographics) => void;
  orgId: string;
  token: string | null;
}) {
  const current = normalizeAudienceDemographics(value);
  const set = (patch: Partial<AudienceDemographics>) => onChange(normalizeAudienceDemographics({ ...current, ...patch }));
  const [query, setQuery] = useState("");
  const [hits, setHits] = useState<DetailedInterest[]>([]);
  const [searchError, setSearchError] = useState("");
  const [searching, setSearching] = useState(false);

  useEffect(() => {
    const q = query.trim();
    if (q.length < 2 || !token) {
      setHits([]);
      setSearchError(q.length >= 2 && !token ? "Sign in to search detailed targeting." : "");
      return;
    }
    const handle = window.setTimeout(() => {
      setSearching(true);
      setSearchError("");
      void api<{ items: DetailedInterest[] }>(
        `/api/v1/orgs/${orgId}/meta-targeting/interests?q=${encodeURIComponent(q)}`,
        { token },
      )
        .then((res) => setHits(normalizeDetailedTargeting(res.items)))
        .catch((err: unknown) => {
          setHits([]);
          setSearchError(err instanceof ApiError ? err.message : "Could not search Meta interests.");
        })
        .finally(() => setSearching(false));
    }, 300);
    return () => window.clearTimeout(handle);
  }, [query, orgId, token]);

  function addInterest(interest: DetailedInterest) {
    if (current.detailedTargeting.some((item) => item.id === interest.id)) return;
    set({ detailedTargeting: [...current.detailedTargeting, interest] });
    setQuery("");
    setHits([]);
  }

  return (
    <div className="space-y-4 rounded-2xl border border-ink/10 bg-white p-4 md:p-5">
      <div>
        <h3 className="font-display text-lg font-semibold">Who to target</h3>
        <p className="mt-1 text-sm text-ink-mute">
          Age, income and gender are saved with this draft and shown on review.
        </p>
      </div>

      <div className="grid gap-4 sm:grid-cols-2">
        <div>
          <label className="label" htmlFor="audience-age-min">
            Minimum age
          </label>
          <select
            id="audience-age-min"
            className="field"
            value={current.ageMin}
            onChange={(e) => set({ ageMin: Number(e.target.value) })}
          >
            {AGES.map((age) => (
              <option key={age} value={age}>
                {age}
              </option>
            ))}
          </select>
        </div>
        <div>
          <label className="label" htmlFor="audience-age-max">
            Maximum age
          </label>
          <select
            id="audience-age-max"
            className="field"
            value={current.ageMax}
            onChange={(e) => set({ ageMax: Number(e.target.value) })}
          >
            {AGES.map((age) => (
              <option key={age} value={age}>
                {age === AUDIENCE_AGE_MAX ? "65+" : age}
              </option>
            ))}
          </select>
        </div>
      </div>

      <fieldset>
        <legend className="label">Gender</legend>
        <div className="flex flex-wrap gap-2">
          {AUDIENCE_GENDERS.map((g) => (
            <button
              key={g.id}
              type="button"
              aria-pressed={current.gender === g.id}
              onClick={() => set({ gender: g.id as AudienceGender })}
              className={
                current.gender === g.id
                  ? "h-[42px] rounded-full border border-signal-dim bg-signal-dim px-4 text-sm font-semibold text-white"
                  : "h-[42px] rounded-full border border-ink/20 bg-white px-4 text-sm font-semibold text-ink hover:border-signal/50"
              }
            >
              {g.label}
            </button>
          ))}
        </div>
      </fieldset>

      <div>
        <label className="label" htmlFor="audience-income">
          Income bracket
        </label>
        <select
          id="audience-income"
          className="field"
          value={current.incomeBracket}
          onChange={(e) => set({ incomeBracket: e.target.value as IncomeBracket })}
        >
          {INCOME_BRACKETS.map((b) => (
            <option key={b.id} value={b.id}>
              {b.label}
            </option>
          ))}
        </select>
        <p className="mt-1 text-xs text-ink-mute">
          Meta&apos;s India option is household income, not a personal salary. Bands are Top 10% through Lower than 50%.
        </p>
      </div>

      <div>
        <label className="label" htmlFor="audience-detailed-targeting">
          Detailed targeting
        </label>
        <p className="mb-2 text-sm text-ink-mute">Include people who match</p>
        <input
          id="audience-detailed-targeting"
          className="field"
          value={query}
          placeholder="Search interests, for example property"
          onChange={(e) => setQuery(e.target.value)}
        />
        <p className="mt-2 rounded-xl bg-mist/70 px-3 py-2 text-sm text-ink">{DETAILED_TARGETING_NOTE}</p>
        {searching ? <p className="mt-1 text-xs text-ink-mute">Searching Meta…</p> : null}
        {searchError ? <p className="mt-1 text-xs text-danger">{searchError}</p> : null}
        {hits.length ? (
          <ul className="mt-2 max-h-56 overflow-auto rounded-xl border border-ink/10">
            {hits.map((hit) => (
              <li key={hit.id}>
                <button
                  type="button"
                  className="flex w-full items-start justify-between gap-3 px-3 py-2 text-left text-sm hover:bg-mist/70"
                  onClick={() => addInterest(hit)}
                >
                  <span>
                    <span className="font-semibold">{hit.name}</span>
                    {hit.path?.length ? <span className="mt-0.5 block text-xs text-ink-mute">{hit.path.join(" · ")}</span> : null}
                  </span>
                  <span className="text-xs text-ink-mute">Add</span>
                </button>
              </li>
            ))}
          </ul>
        ) : null}
        {current.detailedTargeting.length ? (
          <ul className="mt-2 flex flex-wrap gap-2">
            {current.detailedTargeting.map((item) => (
              <li key={item.id}>
                <button
                  type="button"
                  className="rounded-full border border-ink/15 bg-mist/70 px-3 py-1 text-sm"
                  onClick={() =>
                    set({ detailedTargeting: current.detailedTargeting.filter((row) => row.id !== item.id) })
                  }
                >
                  {item.name} ×
                </button>
              </li>
            ))}
          </ul>
        ) : null}
      </div>

      <p className="rounded-xl bg-mist/70 px-3 py-2 text-sm text-ink-mute">{HOUSING_TARGETING_NOTE}</p>
    </div>
  );
}
