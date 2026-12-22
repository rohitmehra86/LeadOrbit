/**
 * Ad rules check: catches text Meta rejects or Indian real-estate rules (RERA, Consumer
 * Protection Act misleading-ad guidelines) don't allow, before the ad goes to Meta.
 *
 * "block" rules are also enforced by the server at launch (keep in sync with
 * backend AdRules.java). "warn" and "tip" only advise.
 */
import type { WizardBrief } from "./campaignWizard";

export type RuleLevel = "block" | "warn" | "tip";

export type RuleHit = {
  level: RuleLevel;
  /** Stable id, one per rule. */
  rule: string;
  /** Where the text was found, e.g. "Offer". Empty for whole-ad checks. */
  field: string;
  /** The words that matched, as typed. Empty for whole-ad checks. */
  match: string;
  /** Why it's a problem, in plain words. */
  why: string;
  /** What to write instead. */
  fix: string;
};

type TextRule = { rule: string; level: RuleLevel; re: RegExp; why: string; fix: string };

const RETURNS_WORDS = "returns?|profits?|rental(?: income)?|income|appreciation|growth|rent";

/** Rules matched against each piece of text. Order = order shown. */
export const TEXT_RULES: TextRule[] = [
  {
    rule: "guaranteed_returns",
    level: "block",
    re: new RegExp(
      `\\b(?:guaranteed?|assured|fixed|confirmed|pakka|pakki)\\s+(?:${RETURNS_WORDS})\\b|\\b(?:${RETURNS_WORDS})\\s+(?:guaranteed?|assured)\\b`,
      "i",
    ),
    why: "Promising returns, rent or price growth is a misleading claim. Meta rejects it and RERA can penalise it.",
    fix: "Describe the project instead, e.g. “Fast-growing location near the airport”.",
  },
  {
    rule: "double_money",
    level: "block",
    re: /\b(?:double|triple|2x|3x)\s+(?:your\s+)?(?:money|investment|paisa)\b|\bpaisa\s+double\b/i,
    why: "“Double your money” style promises are treated as financial scams by Meta.",
    fix: "Remove the promise. Mention location, price or payment plan instead.",
  },
  {
    rule: "risk_free",
    level: "block",
    re: /\b(?:100\s*%\s*(?:safe|secure|risk[\s-]?free)|risk[\s-]?free|zero[\s-]?risk|no[\s-]?risk)\b/i,
    why: "No property investment is risk-free. Meta and consumer law treat this as misleading.",
    fix: "Use facts buyers can check, e.g. “RERA registered · Clear title”.",
  },
  {
    rule: "discrimination",
    level: "block",
    re: /\b(?:only|sirf|exclusively)\s+(?:for\s+)?(?:hindus?|muslims?|jains?|sikhs?|christians?|brahmins?|vegetarians?|veg(?:etarian)?\s+families|punjabis?|marwaris?|bachelors?|families)\b|\bno\s+(?:muslims?|hindus?|christians?|sikhs?|jains?|non[\s-]?veg(?:etarians?)?|bachelors?|sc\/?st)\b|\b(?:jain|hindu|muslim|sikh|christian|brahmin)\s+(?:society|colony|community\s+only)\b|\bveg(?:etarian)?\s+only\b/i,
    why: "Housing ads can't include or exclude people by religion, caste, food habit or family status. Meta bans this for all housing ads.",
    fix: "Remove who the home is “for”. Describe the home, not the buyer.",
  },
  {
    rule: "personal_attributes",
    level: "warn",
    re: /\bare\s+you\s+(?:an?\s+)?(?:nri|divorced|single|widow(?:ed)?|in\s+debt|broke|poor|unemployed|retired|hindu|muslim|sikh|jain|christian)\b/i,
    why: "Meta rejects ads that say or imply they know something personal about the viewer (“Are you an NRI?”).",
    fix: "Speak about the offer: “NRI-friendly payment plans” instead of “Are you an NRI?”.",
  },
  {
    rule: "rera_approved",
    level: "warn",
    re: /\brera\s+(?:approved|certified|sanctioned)\b/i,
    why: "RERA registers projects; it doesn't approve them. “RERA approved” can be called misleading.",
    fix: "Write “RERA registered” with the registration number.",
  },
  {
    rule: "loan_guarantee",
    level: "warn",
    re: /\b(?:100\s*%\s*loan|loan\s+(?:guaranteed?|assured|pakka)|guaranteed?\s+loan|assured\s+loan)\b/i,
    why: "Only a bank can promise a loan. Meta may treat this as a misleading financial claim.",
    fix: "Write “Loan available from leading banks” or name the banks that approved the project.",
  },
  {
    rule: "superlative",
    level: "warn",
    re: /\b(?:best|no\.?\s*1|number\s+one|top[\s-]?most|cheapest|lowest\s+(?:price|rate)s?)\b|#1\b/i,
    why: "Claims like “best” or “cheapest” need proof. Unproven claims are misleading ads under consumer law and can lower Meta delivery.",
    fix: "Use a fact instead: price, size, distance, or what makes it different.",
  },
  {
    rule: "politics",
    level: "warn",
    re: /\b(?:govt\.?|government|sarkari)\s+(?:scheme|yojana|subsidy)\b|\bpm\s*awas\b|\bpmay\b|\bawas\s+yojana\b|\b(?:minister|election|elections|political|politician|bjp|modi)\b/i,
    why: "Words about government schemes, ministers, parties or elections make Meta treat the ad as political. It then rejects it unless your account is authorised for political ads.",
    fix: "Remove the scheme, minister or party name. If the home qualifies for a subsidy, tell buyers on the call or WhatsApp instead.",
  },
  {
    rule: "shouting",
    level: "tip",
    re: /!{3,}|\?{3,}/,
    why: "Lots of “!!!” looks spammy and Meta may show the ad less.",
    fix: "Use one “!” at most.",
  },
];

export type TextField = { field: string; text: string };

/** Checks each text against {@link TEXT_RULES}. One hit per rule per field. */
export function checkTexts(fields: TextField[]): RuleHit[] {
  const out: RuleHit[] = [];
  for (const { field, text } of fields) {
    if (!text || !text.trim()) continue;
    for (const r of TEXT_RULES) {
      const m = text.match(r.re);
      if (m) out.push({ level: r.level, rule: r.rule, field, match: m[0].trim(), why: r.why, fix: r.fix });
    }
  }
  return sortHits(out);
}

const NEW_PROJECT = /pre[\s-]?launch|under construction|development ongoing|new launch/i;

/** Whole-ad checks from the property details (RERA). */
export function checkBriefRera(b: Pick<WizardBrief, "status" | "rera" | "agentRera" | "developer">): RuleHit[] {
  const out: RuleHit[] = [];
  const rera = (b.rera || "").trim();
  const isNew = NEW_PROJECT.test(b.status || "");
  if (isNew && !rera) {
    out.push({
      level: "warn",
      rule: "rera_missing",
      field: "",
      match: "",
      why: /pre[\s-]?launch/i.test(b.status || "")
        ? "Advertising a project before it is RERA registered is not allowed, and ads for new projects must show the RERA number."
        : "Ads for new and under-construction projects must show the project's RERA registration number.",
      fix: "Add the RERA number in step 1. Skip only if the project is exempt (plot area under 500 sq m, or 8 units or fewer).",
    });
  } else if (rera && rera.replace(/[^a-z0-9]/gi, "").length < 6) {
    out.push({
      level: "warn",
      rule: "rera_short",
      field: "",
      match: rera,
      why: "This RERA number looks too short. Buyers check it on the state RERA website.",
      fix: "Copy the full registration number from your RERA certificate.",
    });
  }
  if (b.developer?.trim() && !(b.agentRera || "").trim()) {
    out.push({
      level: "tip",
      rule: "agent_rera",
      field: "",
      match: "",
      why: "When you sell a builder's project, showing your own agent RERA number builds trust.",
      fix: "Add your agent RERA number in step 1.",
    });
  }
  return out;
}

/** Everything the dealer typed or the ad shows, labelled for the user. */
export function briefTexts(
  b: Pick<WizardBrief, "project" | "offer" | "landmarks" | "developer" | "waGreeting" | "waQuestions" | "leadDestination">,
  copy?: { primaryText?: string; headline?: string; description?: string },
): TextField[] {
  const f: TextField[] = [
    { field: "Project name", text: b.project },
    { field: "Developer", text: b.developer },
    { field: "Offer", text: b.offer },
    { field: "Landmarks", text: b.landmarks },
  ];
  if (b.leadDestination === "whatsapp") {
    f.push({ field: "WhatsApp greeting", text: b.waGreeting });
    (b.waQuestions || []).forEach((q, i) => f.push({ field: `WhatsApp question ${i + 1}`, text: q }));
  }
  if (copy) {
    f.push({ field: "Ad text", text: copy.primaryText || "" });
    f.push({ field: "Headline", text: copy.headline || "" });
    f.push({ field: "Description", text: copy.description || "" });
  }
  return f;
}

/** Full check for the review screen. Duplicate rule hits from generated copy are folded into the source field. */
export function checkAd(
  b: WizardBrief,
  copy?: { primaryText?: string; headline?: string; description?: string },
  extra: TextField[] = [],
): RuleHit[] {
  const hits = checkTexts([...briefTexts(b, copy), ...extra]);
  const seen = new Set<string>();
  const folded = hits.filter((h) => {
    const key = `${h.rule}|${h.match.toLowerCase()}`;
    if (seen.has(key)) return false;
    seen.add(key);
    return true;
  });
  return sortHits([...folded, ...checkBriefRera(b)]);
}

const ORDER: Record<RuleLevel, number> = { block: 0, warn: 1, tip: 2 };

function sortHits(h: RuleHit[]): RuleHit[] {
  return [...h].sort((a, b) => ORDER[a.level] - ORDER[b.level]);
}

export function hasBlocking(hits: RuleHit[]): boolean {
  return hits.some((h) => h.level === "block");
}

/** True when text drawn on the image or Reel has wording that must change (checked before saving it). */
export function imageTextBlocked(t: { headline: string; project: string; offer: string; highlights: string[] } & Record<string, unknown>): boolean {
  const fields: TextField[] = Object.entries(t)
    .filter(([, v]) => typeof v === "string")
    .map(([k, v]) => ({ field: k, text: v as string }));
  t.highlights.forEach((h, i) => fields.push({ field: `Feature ${i + 1}`, text: h }));
  return hasBlocking(checkTexts(fields));
}
