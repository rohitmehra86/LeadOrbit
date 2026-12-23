/** Who the campaign should reach, besides the map areas. Saved on the wizard draft. */

export const AUDIENCE_AGE_MIN = 18;
export const AUDIENCE_AGE_MAX = 65;

export type AudienceGender = "all" | "male" | "female";

/** Meta household-income bands shown for India. Labels match Ads Manager, not rupee salaries. */
export type IncomeBracket =
  | "all"
  | "in_top_10"
  | "in_11_20"
  | "in_21_30"
  | "in_31_40"
  | "in_41_50"
  | "in_lower_50";

export const AUDIENCE_GENDERS: { id: AudienceGender; label: string }[] = [
  { id: "all", label: "All genders" },
  { id: "male", label: "Men" },
  { id: "female", label: "Women" },
];

export const INCOME_BRACKETS: { id: IncomeBracket; label: string }[] = [
  { id: "all", label: "All income levels" },
  { id: "in_top_10", label: "Household income (India): Top 10%" },
  { id: "in_11_20", label: "Household income (India): 11–20%" },
  { id: "in_21_30", label: "Household income (India): 21–30%" },
  { id: "in_31_40", label: "Household income (India): 31–40%" },
  { id: "in_41_50", label: "Household income (India): 41–50%" },
  { id: "in_lower_50", label: "Household income (India): Lower than 50%" },
];

export const HOUSING_TARGETING_NOTE =
  "Publish sends the selected age to Meta. A range other than 18–65+ also turns off including people of unknown age on WhatsApp. Gender and income stay saved on the draft. Housing ads still do not send custom gender or income targeting.";

export type DetailedInterest = {
  id: string;
  name: string;
  path?: string[];
};

export const DETAILED_TARGETING_NOTE =
  "Filtering will happen: the ad is shown to people who match these interests, and Meta applies that filter.";

export type AudienceDemographics = {
  ageMin: number;
  ageMax: number;
  gender: AudienceGender;
  incomeBracket: IncomeBracket;
  detailedTargeting: DetailedInterest[];
};

export function defaultAudienceDemographics(): AudienceDemographics {
  return {
    ageMin: AUDIENCE_AGE_MIN,
    ageMax: AUDIENCE_AGE_MAX,
    gender: "all",
    incomeBracket: "all",
    detailedTargeting: [],
  };
}

export function normalizeDetailedTargeting(raw: unknown): DetailedInterest[] {
  if (!Array.isArray(raw)) return [];
  const out: DetailedInterest[] = [];
  const seen = new Set<string>();
  for (const item of raw) {
    if (out.length >= 25 || !item || typeof item !== "object") continue;
    const row = item as { id?: unknown; name?: unknown; path?: unknown };
    const id = String(row.id ?? "").trim();
    const name = String(row.name ?? "").trim();
    if (!/^[0-9]{1,25}$/.test(id) || !name || seen.has(id)) continue;
    seen.add(id);
    const path = Array.isArray(row.path) ? row.path.map((p) => String(p)).filter(Boolean) : undefined;
    out.push(path?.length ? { id, name, path } : { id, name });
  }
  return out;
}

function clampAge(n: unknown, fallback: number): number {
  const v = typeof n === "number" ? n : Number(n);
  if (!Number.isFinite(v)) return fallback;
  return Math.min(AUDIENCE_AGE_MAX, Math.max(AUDIENCE_AGE_MIN, Math.round(v)));
}

export function normalizeAudienceDemographics(
  raw: (Partial<AudienceDemographics> & { detailedTargeting?: unknown }) | null | undefined,
): AudienceDemographics {
  const base = defaultAudienceDemographics();
  const ageMin = clampAge(raw?.ageMin, base.ageMin);
  const ageMax = clampAge(raw?.ageMax, base.ageMax);
  const gender = AUDIENCE_GENDERS.some((g) => g.id === raw?.gender) ? (raw!.gender as AudienceGender) : base.gender;
  const incomeBracket = INCOME_BRACKETS.some((b) => b.id === raw?.incomeBracket)
    ? (raw!.incomeBracket as IncomeBracket)
    : base.incomeBracket;
  return {
    ageMin: Math.min(ageMin, ageMax),
    ageMax: Math.max(ageMin, ageMax),
    gender,
    incomeBracket,
    detailedTargeting: normalizeDetailedTargeting(raw?.detailedTargeting),
  };
}

export function audienceDemographicsLine(d: Partial<AudienceDemographics> & { detailedTargeting?: unknown }): string {
  const n = normalizeAudienceDemographics(d);
  const gender = AUDIENCE_GENDERS.find((g) => g.id === n.gender)?.label || "All genders";
  const income = INCOME_BRACKETS.find((b) => b.id === n.incomeBracket)?.label || "All income levels";
  const interests = n.detailedTargeting.map((item) => item.name).join(", ");
  return `Ages ${n.ageMin}–${n.ageMax} · ${gender} · ${income}${interests ? ` · Interests: ${interests}` : ""}`;
}

/** Review copy under the saved audience. Interest filtering is mentioned only when interests were chosen. */
export function whoToTargetReviewNote(d: Partial<AudienceDemographics> & { detailedTargeting?: unknown }): string {
  const age =
    "Publish sends this age to Meta. A range other than 18–65+ also excludes people of unknown age on WhatsApp.";
  return normalizeAudienceDemographics(d).detailedTargeting.length
    ? `${age} Selected interests filter who sees the ad, and Meta applies that filter.`
    : age;
}

/** Image creatives keep the designed text layover. Videos do not. */
export function creativeUsesTextOverlay(kind: "image" | "video"): boolean {
  return kind === "image";
}
