"use client";

import {
  AUDIENCE_AGE_MAX,
  AUDIENCE_AGE_MIN,
  AUDIENCE_GENDERS,
  HOUSING_TARGETING_NOTE,
  INCOME_BRACKETS,
  type AudienceDemographics,
  type AudienceGender,
  type IncomeBracket,
  normalizeAudienceDemographics,
} from "@/lib/audienceTargeting";

const AGES = Array.from({ length: AUDIENCE_AGE_MAX - AUDIENCE_AGE_MIN + 1 }, (_, i) => AUDIENCE_AGE_MIN + i);

export function WizardAudienceFields({
  value,
  onChange,
}: {
  value: AudienceDemographics;
  onChange: (next: AudienceDemographics) => void;
}) {
  const current = normalizeAudienceDemographics(value);
  const set = (patch: Partial<AudienceDemographics>) => onChange(normalizeAudienceDemographics({ ...current, ...patch }));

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

      <p className="rounded-xl bg-mist/70 px-3 py-2 text-sm text-ink-mute">{HOUSING_TARGETING_NOTE}</p>
    </div>
  );
}
