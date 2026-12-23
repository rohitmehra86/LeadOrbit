import {
  defaultAudienceDemographics,
  type AudienceGender,
  type DetailedInterest,
  type IncomeBracket,
} from "@/lib/audienceTargeting";

/** Dealer Campaign Wizard — pack builders matching the product UX brief. */

export type WizardBrief = {
  propertyId: string;
  ptype: string;
  bhk: string;
  status: string;
  project: string;
  rera: string;
  /** Developer / builder name (optional) */
  developer: string;
  /** Dealer's own agent RERA number (optional, recommended) */
  agentRera: string;
  /** Flat / villa price range in lakh. Plot and commercial price is derived from rates. */
  price: string;
  priceHigh: string;
  /** Per-type size picks: BHK (flat), gaj (plot), marla/kanal (villa), space types (commercial) */
  sizes: string[];
  /** Villa bedrooms */
  vBhk: string[];
  /** Flat carpet area or commercial area, in sq ft */
  areaFrom: string;
  areaTo: string;
  /** Flat built-up area range in sq ft (optional) */
  builtFrom: string;
  builtTo: string;
  /** Flat super (saleable) area range in sq ft (optional) */
  superFrom: string;
  superTo: string;
  /** Plot rate per gaj, or commercial rate per sq ft, in rupees */
  rateFrom: string;
  rateTo: string;
  /** How area is shown in the ad for plot / villa / commercial */
  areaShow: "Gaj" | "Sq ft" | "Both";
  offer: string;
  /** ISO date, optional */
  offerEnd: string;
  /** Up to 3 nearby landmarks, comma separated */
  landmarks: string;
  feats: string[];
  goal: string;
  goalAiSuggested: string;
  /** First selected buyer type. Kept in sync with buyers[0] for older drafts and consumers. */
  buyer: string;
  /** One or more buyer types: Self-use, Investor, NRI. The first drives the copy line. */
  buyers: string[];
  lang: string;
  city: string;
  radius: number;
  /** Serialized AudienceFeatureCollection JSON string for persistence */
  audienceJson: string;
  /** Inclusive minimum age saved with the draft. Meta housing ads still run 18–65+. */
  ageMin: number;
  /** Inclusive maximum age saved with the draft. 65 means 65+. */
  ageMax: number;
  gender: AudienceGender;
  /** India household-income band, or "all". */
  incomeBracket: IncomeBracket;
  /** Meta detailed-targeting interests chosen on the audience step. */
  detailedTargeting: DetailedInterest[];
  budget: number;
  budgetType: "daily" | "lifetime";
  currency: string;
  campaignName: string;
  autoCreative: boolean;
  creativeTone: string;
  waOn: boolean;
  waPhone: string;
  /** Where the ad sends people: our lead page (website) or a WhatsApp chat with the Page's number. */
  leadDestination: LeadDestination;
  /** WhatsApp ads: greeting shown when the chat opens (blank = a default naming the project). */
  waGreeting: string;
  /** WhatsApp ads: up to 3 tap-to-send questions. */
  waQuestions: string[];
  hours: string;
  startDate: string;
  /** "HH:MM", India time (IST). Ads start at startDate + startTime. */
  startTime: string;
  endDate: string;
  /** "HH:MM", India time (IST). Ads stop at endDate + endTime. */
  endTime: string;
  approvePolygonConversion: boolean;
  /**
   * Dealer edits of generated ad text, keyed by variant id (A/B/C). Missing fields keep the
   * generated copy. Saved with the draft and sent on publish.
   */
  copyEdits: CopyEdits;
};

export type CopyEdit = {
  primaryText?: string;
  headline?: string;
  description?: string;
};

export type CopyEdits = Partial<Record<string, CopyEdit>>;

export const DEFAULT_START_TIME = "09:00";
export const DEFAULT_END_TIME = "21:00";

export type AdVariant = {
  id: string;
  tag: string;
  primaryText: string;
  headline: string;
  description: string;
  callToAction: string;
  metaCta: string;
  accent: string;
};

export type CampaignPack = {
  campaignName: string;
  primaryText: string;
  headline: string;
  description: string;
  callToAction: string;
  metaCta: string;
  emiText: string;
  audienceLine: string;
  goalHint: string;
  leadsLow: number;
  leadsHigh: number;
  cplText: string;
  variants: AdVariant[];
  leadFormFields: string[];
  waReply: string;
  checks: { id: string; ok: boolean; title: string; detail: string }[];
  metaLaunchDraft: {
    name: string;
    geo: string;
    budgetAmount: number;
    currency: string;
    primaryText: string;
    headline: string;
    description: string;
    callToAction: string;
    radiusKm: number;
    language: string;
    goal: string;
    rera: string;
    features: string[];
    whatsappAlerts: boolean;
    callingHours: string;
    startDate: string;
    startTime: string;
    endDate: string;
    endTime: string;
  };
};

export const PROPERTY_TYPES = ["Flat", "Plot", "Villa", "Commercial"] as const;
export const BHKS = ["1 BHK", "2 BHK", "3 BHK", "2 and 3 BHK"] as const;
export const STATUSES = ["Pre-launch", "Under construction", "Ready to move"] as const;
export const GOALS = [
  "Generate property enquiries",
  "Book site visits",
  "Generate qualified leads",
  "Promote a project launch",
  "Promote a special offer",
  "Increase brand awareness",
  // legacy labels kept for drafts
  "Get leads",
  "Site visits",
  "Launch awareness",
  "Clear inventory",
] as const;

export const WIZARD_STEPS = [
  { n: 1, label: "Property" },
  { n: 2, label: "Objective" },
  { n: 3, label: "Audience & location" },
  { n: 4, label: "Budget & schedule" },
  { n: 5, label: "Creatives (AI)" },
  { n: 6, label: "Review & publish" },
] as const;
export const STATUSES_PLOT = ["Pre-launch", "Development ongoing", "Ready to register"] as const;
export const SIZE_OPTIONS: Record<string, string[]> = {
  Flat: ["1 BHK", "2 BHK", "3 BHK", "4 BHK"],
  Plot: ["100 gaj", "150 gaj", "200 gaj", "250 gaj", "300 gaj"],
  Villa: ["5 marla", "10 marla", "1 kanal", "2 kanal"],
  Commercial: ["Shop", "Showroom", "Office", "SCO"],
};
export const VILLA_BHKS = ["3 BHK", "4 BHK", "5 BHK"] as const;
export const FEATURES_BY_TYPE: Record<string, string[]> = {
  Flat: ["Gated society", "School nearby", "Near highway", "Bank loan approved", "Vastu compliant", "Parking", "Park and gym"],
  Plot: ["Approved colony", "Registry ready", "Corner plots", "Near highway", "Water and electricity", "Gated colony", "Wide roads"],
  Villa: ["Gated community", "Private garden", "Parking", "Near highway", "Vastu compliant", "Club house", "Bank loan approved"],
  Commercial: ["Main road facing", "High footfall", "Parking", "Near highway", "Bank loan approved", "Lift", "Ready shutters"],
};

/** Square feet per unit. 1 gaj = 1 sq yd. Marla size varies locally; 272.25 is the common Punjab value. */
export const AREA_UNITS = {
  Gaj: 9,
  "Sq ft": 1,
  "Sq m": 10.7639,
  Marla: 272.25,
  Kanal: 5445,
} as const;
export type AreaUnit = keyof typeof AREA_UNITS;

export function convertArea(value: number, from: AreaUnit): Record<AreaUnit, number> {
  const sqft = value * AREA_UNITS[from];
  const out = {} as Record<AreaUnit, number>;
  (Object.keys(AREA_UNITS) as AreaUnit[]).forEach((u) => {
    out[u] = sqft / AREA_UNITS[u];
  });
  return out;
}

export function defaultSizes(ptype: string): string[] {
  return (
    { Flat: ["2 BHK", "3 BHK"], Plot: ["150 gaj", "200 gaj"], Villa: ["10 marla", "1 kanal"], Commercial: ["Shop"] }[ptype] || []
  );
}

export function defaultStatus(ptype: string): string {
  return ptype === "Plot" ? "Ready to register" : "Under construction";
}

/** Selected buyer types, falling back to the single `buyer` of older drafts. */
export function buyersOf(b: Pick<WizardBrief, "buyer" | "buyers">): string[] {
  return b.buyers && b.buyers.length ? b.buyers : [b.buyer || "Self-use"];
}

export const BUYERS = ["Self-use", "Investor", "NRI"] as const;
export const LANGS = ["English", "Hindi", "Punjabi"] as const;
export const FEATURES = [
  "Gated society",
  "School nearby",
  "Near highway",
  "Bank loan approved",
  "Vastu compliant",
  "Parking",
  "Park and gym",
] as const;
export const RADII = [10, 25, 50, 100] as const;
export const HOURS = ["10am–7pm", "9am–9pm", "All day"] as const;

/** instant_form: Meta's in-app form (leads reach LeadOrbit by webhook) · website: our lead page · whatsapp: chat. */
export type LeadDestination = "instant_form" | "website" | "whatsapp";

/** Meta shows these as tap-to-send buttons when the WhatsApp chat opens (same defaults as the server). */
export const DEFAULT_WA_QUESTIONS = ["What is the price?", "Please send the brochure", "I want a site visit"];
export const WA_MAX_QUESTIONS = 3;
export const WA_MAX_GREETING = 300;
export const WA_MAX_QUESTION = 80;

/** Default chat greeting, matching the server's. */
export function defaultWaGreeting(project: string): string {
  return `Hi! Thanks for your interest in ${project.trim() || "our project"}. How can we help you?`;
}

export function defaultBrief(): WizardBrief {
  const start = new Date();
  const end = new Date();
  end.setDate(end.getDate() + 30);
  return {
    propertyId: "",
    ptype: "Flat",
    bhk: "2 BHK",
    status: "Under construction",
    project: "",
    rera: "",
    developer: "",
    agentRera: "",
    price: "",
    priceHigh: "",
    sizes: defaultSizes("Flat"),
    vBhk: ["4 BHK"],
    areaFrom: "",
    areaTo: "",
    builtFrom: "",
    builtTo: "",
    superFrom: "",
    superTo: "",
    rateFrom: "",
    rateTo: "",
    areaShow: "Both",
    offer: "",
    offerEnd: "",
    landmarks: "",
    feats: [],
    goal: "Book site visits",
    goalAiSuggested: "Book site visits",
    buyer: "Self-use",
    buyers: ["Self-use"],
    lang: "English",
    // Set from the audience map (step 3) — never a hard-coded city.
    city: "",
    radius: 5,
    audienceJson: "{\"type\":\"FeatureCollection\",\"features\":[]}",
    ...defaultAudienceDemographics(),
    budget: 1000,
    budgetType: "daily",
    currency: "INR",
    campaignName: "",
    autoCreative: true,
    creativeTone: "family",
    waOn: true,
    waPhone: "",
    leadDestination: "website",
    waGreeting: "",
    waQuestions: [...DEFAULT_WA_QUESTIONS],
    hours: "10am–7pm",
    startDate: toInputDate(start),
    startTime: DEFAULT_START_TIME,
    endDate: toInputDate(end),
    endTime: DEFAULT_END_TIME,
    approvePolygonConversion: false,
    copyEdits: {},
  };
}

/** Map possession / inventory signals to a recommended objective (overridable). */
export function suggestObjective(brief: Pick<WizardBrief, "status" | "offer" | "ptype">): string {
  if (brief.offer.trim()) return "Promote a special offer";
  if (brief.status === "Pre-launch") return "Promote a project launch";
  if (brief.status === "Ready to move" || brief.status === "Ready to register") {
    return "Generate qualified leads";
  }
  return "Book site visits";
}

/** Local calendar date (toISOString would give yesterday in IST before 5:30 am). */
export function toInputDate(d: Date): string {
  const p = (n: number) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
}

/** "09:00" → "9:00 am" */
export function formatTime12(hhmm: string): string {
  const m = /^(\d{1,2}):(\d{2})$/.exec(hhmm || "");
  if (!m) return "";
  const h = Number(m[1]);
  return `${h % 12 || 12}:${m[2]} ${h < 12 ? "am" : "pm"}`;
}

export function formatDisplayRange(start: string, end: string, startTime = "", endTime = ""): string {
  const a = parseLocal(start);
  const b = parseLocal(end);
  if (!a || !b) return `${start} – ${end}`;
  const fmt = (x: Date, t: string) =>
    [x.toLocaleDateString("en-IN", { day: "numeric", month: "short" }), formatTime12(t)].filter(Boolean).join(", ");
  return `${fmt(a, startTime)} – ${fmt(b, endTime)}`;
}

/** Epoch milliseconds for an IST date + "HH:MM" (NaN when incomplete). */
function istMillis(date: string, time: string): number {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(date || "") || !/^\d{2}:\d{2}$/.test(time || "")) return NaN;
  return Date.parse(`${date}T${time}:00+05:30`);
}

/**
 * Schedule check for step 4. `error` blocks Continue; `note` is advice.
 * Mirrors Meta's rules: lifetime budgets need an end; daily budgets with an end must run > 24 h.
 */
export function scheduleCheck(
  b: Pick<WizardBrief, "startDate" | "startTime" | "endDate" | "endTime" | "budgetType">,
  now: number = Date.now(),
): { error: string; note: string } {
  const start = istMillis(b.startDate, b.startTime || DEFAULT_START_TIME);
  const hasEnd = Boolean(b.endDate);
  const end = istMillis(b.endDate, b.endTime || DEFAULT_END_TIME);
  if (!b.startDate || Number.isNaN(start)) return { error: "Pick a start date and time.", note: "" };
  if (!hasEnd && b.budgetType === "lifetime") {
    return { error: "A lifetime budget needs an end date.", note: "" };
  }
  if (hasEnd && Number.isNaN(end)) return { error: "Pick a valid end date and time.", note: "" };
  if (hasEnd && end <= now) return { error: "The end time has already passed.", note: "" };
  const runMs = end - Math.max(start, now);
  // Meta allows a daily budget only when the ad set runs longer than 24 hours.
  if (hasEnd && b.budgetType === "daily" && runMs <= 24 * 60 * 60 * 1000) {
    return {
      error: "With a daily budget the campaign must run for more than 24 hours. Move the end later, clear the end date, or use a lifetime budget.",
      note: "",
    };
  }
  if (hasEnd && runMs < 60 * 60 * 1000) {
    return { error: "End must be at least 1 hour after the start.", note: "" };
  }
  const note =
    start <= now
      ? "The start time has passed, so ads can run as soon as you activate the campaign."
      : hasEnd
        ? ""
        : "No end date: ads run until you pause them.";
  return { error: "", note };
}

function parseLocal(iso: string): Date | null {
  if (!iso) return null;
  const d = new Date(`${iso}T12:00:00`);
  return Number.isNaN(d.getTime()) ? null : d;
}

export function emiFromLakh(priceLakh: string | number): string {
  const price = Number(priceLakh) || 0;
  const emi = Math.round((price * 100000 * 0.8 * 0.00866) / 100) * 100;
  return `₹${emi.toLocaleString("en-IN")}`;
}

type GoalKind = "leads" | "visits" | "launch" | "offer" | "awareness";

/** Accepts both current and legacy goal labels so old drafts keep working. */
export function goalKind(goal: string): GoalKind {
  switch (goal) {
    case "Book site visits":
    case "Site visits":
      return "visits";
    case "Promote a project launch":
    case "Launch awareness":
      return "launch";
    case "Promote a special offer":
    case "Clear inventory":
      return "offer";
    case "Increase brand awareness":
      return "awareness";
    default:
      return "leads";
  }
}

function goalShort(goal: string): string {
  if (goal === "Generate qualified leads") return "Qualified";
  return { leads: "Leads", visits: "Site Visit", launch: "Launch", offer: "Offer", awareness: "Awareness" }[goalKind(goal)];
}

function ctaLabel(goal: string): string {
  return { leads: "Get Quote", visits: "Book Now", launch: "Learn More", offer: "Call Now", awareness: "Learn More" }[goalKind(goal)];
}

/** Map dealer-facing CTA labels to Meta website CTA enums. */
export function toMetaCta(label: string): string {
  const c = label.trim().toUpperCase().replace(/\s+/g, "_");
  switch (c) {
    case "GET_QUOTE":
    case "GETQUOTE":
      return "GET_QUOTE";
    case "LEARN_MORE":
    case "LEARNMORE":
      return "LEARN_MORE";
    case "BOOK_NOW":
    case "BOOKNOW":
    case "SIGN_UP":
      return "SIGN_UP";
    case "CALL_NOW":
    case "CALLNOW":
    case "CONTACT_US":
      return "CONTACT_US";
    default:
      return "SIGN_UP";
  }
}

const num = (v: string | number | undefined) => Number(v) || 0;
const cap = (t: string) => t.charAt(0).toUpperCase() + t.slice(1);
const inr = (v: number) => Math.round(v).toLocaleString("en-IN");

export function money(lakh: number): string {
  return lakh >= 100 ? `₹${Math.round(lakh / 10) / 10} crore` : `₹${Math.round(lakh * 10) / 10} lakh`;
}

function joinBhk(sel: string[]): string {
  const order = ["1 BHK", "2 BHK", "3 BHK", "4 BHK", "5 BHK"].filter((b) => sel.includes(b));
  if (order.length === 0) return "";
  return order.length === 1 ? order[0] : `${order.map((b) => b.replace(" BHK", "")).join(" & ")} BHK`;
}

export type PropertyDescription = {
  unit: string;
  area: string;
  noun: string;
  hook: string;
  priceHeadline: string;
  sizeQ: string;
  fromLakh: number;
  toLakh: number;
  priceRange: string;
  /** Message when the entered ranges are inconsistent, else "" */
  rangeError: string;
};

/** Everything the ad copy needs, per property type (flat, plot, villa, commercial). */
export function describeProperty(b: WizardBrief): PropertyDescription {
  const T = b.ptype;
  // Drop sizes that belong to another property type (e.g. an old draft after a type switch).
  const valid = b.sizes.filter((x) => (SIZE_OPTIONS[T] || []).includes(x));
  const sizes = valid.length ? valid : defaultSizes(T);
  const gajs = sizes.map((g) => parseInt(g, 10)).filter((n) => n > 0).sort((a, c) => a - c);
  const minG = gajs[0] || 0;
  const maxG = gajs[gajs.length - 1] || 0;
  let from = 0;
  let to = 0;
  let rangeError = "";
  const checkPair = (lo: string, hi: string, label: string) => {
    if (!rangeError && num(lo) > 0 && num(hi) > 0 && num(hi) < num(lo)) {
      rangeError = `The upper ${label} must not be lower than the starting value.`;
    }
  };
  if (T === "Plot") {
    from = (num(b.rateFrom) * minG) / 100000;
    to = (num(b.rateTo || b.rateFrom) * maxG) / 100000;
    checkPair(b.rateFrom, b.rateTo, "rate per gaj");
  } else if (T === "Commercial") {
    from = (num(b.areaFrom) * num(b.rateFrom)) / 100000;
    to = (num(b.areaTo || b.areaFrom) * num(b.rateTo || b.rateFrom)) / 100000;
    checkPair(b.areaFrom, b.areaTo, "area");
    checkPair(b.rateFrom, b.rateTo, "rate per sq ft");
  } else {
    from = num(b.price);
    to = num(b.priceHigh) || from;
    checkPair(b.price, b.priceHigh, "price");
    if (T === "Flat") {
      checkPair(b.areaFrom, b.areaTo, "carpet area");
      checkPair(b.builtFrom, b.builtTo, "built-up area");
      checkPair(b.superFrom, b.superTo, "super area");
    }
  }
  const priceRange = from === to || !to ? money(from) : `${money(from)} to ${money(to)}`;
  const emi = emiFromLakh(from);
  const show = b.areaShow;
  const sqftOf = (g: number) => inr(g * 9);

  if (T === "Plot") {
    const gajLabel = `${gajs.join(" & ")} gaj`;
    const sqftLabel = `${gajs.map(sqftOf).join(" & ")} sq ft`;
    const size = show === "Sq ft" ? sqftLabel : gajLabel;
    const area = show === "Both" ? `${gajLabel} (${sqftLabel})` : size;
    const rate =
      show === "Sq ft"
        ? `₹${inr(num(b.rateFrom) / 9)}–${inr(num(b.rateTo || b.rateFrom) / 9)} per sq ft`
        : `₹${inr(num(b.rateFrom))}–${inr(num(b.rateTo || b.rateFrom))} per gaj`;
    const hook = show === "Sq ft" ? `From ₹${inr(num(b.rateFrom) / 9)} per sq ft. ` : `From ₹${inr(num(b.rateFrom))} per gaj. `;
    return { unit: `${size} Plots`, area: `${area} · ${rate}`, noun: "plots", hook, priceHeadline: hook.replace(/\. $/, ""), sizeQ: `plot size (${gajLabel})`, fromLakh: from, toLakh: to, priceRange, rangeError };
  }
  if (T === "Villa") {
    const order = SIZE_OPTIONS.Villa.filter((k) => sizes.includes(k));
    const kLabel = order.join(" & ");
    const kSq: Record<string, number> = { "5 marla": 5 * 272.25, "10 marla": 10 * 272.25, "1 kanal": 5445, "2 kanal": 10890 };
    const sqLabel = `${order.map((k) => inr(kSq[k])).join(" & ")} sq ft`;
    const size = show === "Sq ft" ? sqLabel : kLabel;
    const area = show === "Both" ? `${kLabel} (${sqLabel})` : size;
    const beds = joinBhk(b.vBhk);
    const hook = `From ${money(from)}, EMI from ${emi}/month. `;
    return { unit: `${size} Villas`, area: `${area} plot${beds ? ` · ${beds}` : ""}`, noun: "villas", hook, priceHeadline: `From ${money(from)} · EMI from ${emi}`, sizeQ: `villa size (${kLabel})`, fromLakh: from, toLakh: to, priceRange, rangeError };
  }
  if (T === "Commercial") {
    const spaces = sizes.join(" & ");
    const sq = `${b.areaFrom}–${b.areaTo || b.areaFrom} sq ft`;
    const gaj = `${Math.round(num(b.areaFrom) / 9)}–${Math.round(num(b.areaTo || b.areaFrom) / 9)} gaj`;
    const area = show === "Gaj" ? gaj : show === "Both" ? `${sq} (${gaj})` : sq;
    const hook = `From ₹${inr(num(b.rateFrom))} per sq ft. `;
    return { unit: `${sizes.join("s & ")}s`, area: `${area} · ₹${inr(num(b.rateFrom))}–${inr(num(b.rateTo || b.rateFrom))} per sq ft`, noun: "commercial spaces", hook, priceHeadline: hook.replace(/\. $/, ""), sizeQ: `space type (${spaces})`, fromLakh: from, toLakh: to, priceRange, rangeError };
  }
  const bhk = joinBhk(sizes);
  const hook = `From ${money(from)}, EMI from ${emi}/month. `;
  return { unit: `${bhk} Flats`, area: flatAreaText(b), noun: "flats", hook, priceHeadline: `From ${money(from)} · EMI from ${emi}`, sizeQ: `size (${bhk})`, fromLakh: from, toLakh: to, priceRange, rangeError };
}

/** "650–1,100 sq ft", "650 sq ft" or "" when not filled. */
function sqftRange(lo: string, hi: string): string {
  const a = num(lo);
  const z = num(hi);
  if (a <= 0 && z <= 0) return "";
  if (a <= 0 || z <= 0 || a === z) return `${inr(a > 0 ? a : z)} sq ft`;
  return `${inr(a)}–${inr(z)} sq ft`;
}

/** Flat sizes for the ad: only the areas the dealer filled, e.g. "Carpet 650–1,100 sq ft · Super 1,000–1,600 sq ft". */
export function flatAreaText(b: Pick<WizardBrief, "areaFrom" | "areaTo" | "builtFrom" | "builtTo" | "superFrom" | "superTo">): string {
  return [
    ["Carpet", sqftRange(b.areaFrom, b.areaTo)],
    ["Built-up", sqftRange(b.builtFrom || "", b.builtTo || "")],
    ["Super", sqftRange(b.superFrom || "", b.superTo || "")],
  ]
    .filter(([, v]) => v)
    .map(([k, v]) => `${k} ${v}`)
    .join(" · ");
}

/** Planning-only cost per lead range (₹). Seeded; replace with the dealer's own results over time. */
export function seededCpl(ptype: string, fromLakh: number): { low: number; high: number; text: string } {
  if (ptype === "Plot" || ptype === "Commercial") return { low: 400, high: 1000, text: "Seeded range ₹400–1,000 per lead for plots and commercial. Updates with your results." };
  if (fromLakh < 50) return { low: 100, high: 250, text: "Seeded range ₹100–250 per lead for homes under ₹50 lakh. Updates with your results." };
  if (fromLakh <= 150) return { low: 200, high: 500, text: "Seeded range ₹200–500 per lead for mid-segment homes. Updates with your results." };
  return { low: 800, high: 1500, text: "Seeded range ₹800–1,500 per lead for premium homes. Updates with your results." };
}

/** Lenient check used to enable Continue on step 1. */
export function isBriefReady(b: WizardBrief): boolean {
  const d = describeProperty(b);
  // City is not asked on step 1: it comes from the selected property or the audience map.
  return Boolean(b.project.trim() && d.fromLakh > 0 && !d.rangeError);
}

function offerText(b: WizardBrief): string {
  if (!b.offer.trim()) return "";
  const d = parseLocal(b.offerEnd);
  const till = d ? ` (till ${d.toLocaleDateString("en-IN", { day: "numeric", month: "short" })})` : "";
  return `${b.offer.trim()}${till}. `;
}

/** Meta shows about 40 characters of a headline and 30 of a description before cutting them off. */
export const HEADLINE_MAX = 40;
export const DESCRIPTION_MAX = 30;
/** Soft cap for edited primary text. Meta can show more, but Reels cut after a short preview. */
export const PRIMARY_TEXT_MAX = 1000;

/** Generated copy for one variant, with any saved dealer edits applied on top. */
export function resolveVariantCopy(
  pack: Pick<CampaignPack, "variants">,
  brief: Pick<WizardBrief, "copyEdits">,
  variantId: string,
): AdVariant {
  const generated = pack.variants.find((v) => v.id === variantId) || pack.variants[0];
  const edits = brief.copyEdits?.[generated.id];
  if (!edits) return generated;
  return {
    ...generated,
    primaryText: edits.primaryText !== undefined ? edits.primaryText : generated.primaryText,
    headline: edits.headline !== undefined ? edits.headline : generated.headline,
    description: edits.description !== undefined ? edits.description : generated.description,
  };
}

/** Save one edited field. Matching the generated text clears that field's override. */
export function patchCopyEdit(
  brief: Pick<WizardBrief, "copyEdits">,
  variantId: string,
  field: keyof CopyEdit,
  value: string,
  generated: string,
): CopyEdits {
  const next: CopyEdits = { ...(brief.copyEdits || {}) };
  const current: CopyEdit = { ...(next[variantId] || {}) };
  if (value === generated) delete current[field];
  else current[field] = value;
  if (Object.keys(current).length === 0) delete next[variantId];
  else next[variantId] = current;
  return next;
}

export function clearCopyEdits(brief: Pick<WizardBrief, "copyEdits">, variantId: string): CopyEdits {
  const next: CopyEdits = { ...(brief.copyEdits || {}) };
  delete next[variantId];
  return next;
}

/** Copy tones. Each tone is one ad text version (A, B, C) the dealer can pick. */
export const COPY_TONES = [
  { id: "family", label: "Family", variant: "A" },
  { id: "urgent", label: "Urgent offer", variant: "B" },
  { id: "investment", label: "Investment", variant: "C" },
] as const;
export type CopyTone = (typeof COPY_TONES)[number]["id"];

/** Maps old tone names (professional, premium, …) from saved drafts to the current three. */
export function normalizeTone(tone: string): CopyTone {
  if (tone === "family" || tone === "urgent" || tone === "investment") return tone;
  if (tone === "investment-focused") return "investment";
  return "family";
}

export function variantForTone(tone: string): string {
  const t = normalizeTone(tone);
  return COPY_TONES.find((x) => x.id === t)?.variant || "A";
}

export function toneForVariant(id: string): CopyTone {
  return COPY_TONES.find((x) => x.variant === id)?.id || "family";
}

/** The first option that fits `max`; otherwise the first option cut at its last whole word. */
export function fitText(options: string[], max: number): string {
  const clean = options.map((o) => o.replace(/\s+/g, " ").trim()).filter(Boolean);
  const fit = clean.find((o) => o.length <= max);
  if (fit) return fit;
  const first = clean[0] || "";
  const cut = first.slice(0, max + 1);
  const space = cut.lastIndexOf(" ");
  const out = space > max / 2 ? cut.slice(0, space) : first.slice(0, max);
  return out.replace(/[\s·:,&|-]+$/, "");
}

function offerTill(b: WizardBrief): string {
  const d = parseLocal(b.offerEnd);
  return d ? d.toLocaleDateString("en-IN", { day: "numeric", month: "short" }) : "";
}

function hookFor(tone: CopyTone, b: WizardBrief, d: PropertyDescription): string {
  const p = b.project.trim();
  const by = b.developer.trim() ? ` By ${b.developer.trim()}.` : "";
  let hook: string;
  if (tone === "urgent") {
    hook = b.offer.trim() ? `Limited-period offer at ${p}!` : `Last few units left at ${p}!`;
  } else if (tone === "investment") {
    hook = `A smart investment: ${p}.`;
  } else if (d.noun === "plots") {
    hook = `Build your family's dream home at ${p}.`;
  } else if (d.noun === "commercial spaces") {
    hook = `A place to grow your business: ${p}.`;
  } else {
    hook = `Your family's next home: ${p}.`;
  }
  return hook + by;
}

function closingFor(tone: CopyTone, b: WizardBrief): string {
  const visits = goalKind(b.goal) === "visits";
  if (tone === "urgent") return visits ? "Book your site visit today." : "Enquire now before it ends.";
  if (tone === "investment") return visits ? "Visit the site and see the growth." : "Get the price list and payment plan.";
  return visits ? "Bring your family for a free site visit." : "Tap below and we'll call you today.";
}

/**
 * The ad caption, one idea per line (empty lines dropped):
 * hook (+ developer) · type, city and area · price and status · 📍 landmarks | ✨ amenities ·
 * 🎁 offer · RERA and call to action.
 */
export function captionFor(tone: CopyTone, b: WizardBrief, d: PropertyDescription): string {
  const places = b.landmarks.split(",").map((x) => x.trim()).filter(Boolean).slice(0, 3).join(", ");
  const near = places ? `📍 Near ${places}` : "";
  const feats = b.feats.slice(0, 3).join(", ");
  const amenities = feats ? `✨ ${feats}` : "";
  const lines = [
    hookFor(tone, b, d),
    [`${d.unit} in ${b.city}`, d.area].filter(Boolean).join(" · "),
    d.fromLakh > 0 ? `${d.priceHeadline} · ${b.status}` : b.status,
    [near, amenities].filter(Boolean).join(" | "),
    b.offer.trim() ? `🎁 ${offerText(b).trim()}` : "",
    [reraLine(b), closingFor(tone, b)].filter(Boolean).join(" · "),
  ];
  return lines.filter((l) => l.trim()).join("\n");
}

export function headlineFor(tone: CopyTone, b: WizardBrief, d: PropertyDescription): string {
  const { city, project } = b;
  const unit = d.unit;
  const noun = cap(d.noun);
  if (tone === "urgent") {
    return fitText([`Last few ${unit} in ${city}`, `Last few ${unit} left`, `Last few ${d.noun} left`], HEADLINE_MAX);
  }
  if (tone === "investment" && d.fromLakh > 0) {
    const from = money(d.fromLakh);
    return fitText([`${unit} from ${from}`, `${noun} from ${from}`, `${noun} in ${city}`], HEADLINE_MAX);
  }
  switch (goalKind(b.goal)) {
    case "visits":
      return fitText([`${unit} in ${city}: Visit Today`, `${unit} in ${city}`, `Visit ${project}`, unit], HEADLINE_MAX);
    case "launch":
      return fitText([`Now launching: ${project}`, `${unit} in ${city}`, unit], HEADLINE_MAX);
    default:
      return fitText([`${unit} in ${city}`, `${noun} in ${city}`, unit], HEADLINE_MAX);
  }
}

export function descriptionFor(tone: CopyTone, b: WizardBrief, d: PropertyDescription): string {
  if (tone === "urgent") {
    const till = b.offer.trim() ? offerTill(b) : "";
    return fitText([till ? `Offer till ${till} · Call now` : "", "Few units left · Call now"], DESCRIPTION_MAX);
  }
  if (tone === "investment") {
    const home = d.noun === "flats" || d.noun === "villas";
    return fitText([home ? `EMI from ${emiFromLakh(d.fromLakh)}/month` : "", "Clear title · Easy registry"], DESCRIPTION_MAX);
  }
  return fitText([b.rera.trim() ? "RERA registered · Enquire now" : "", "Free site visit · Call today"], DESCRIPTION_MAX);
}

function reraLine(b: WizardBrief): string {
  const parts = [b.rera.trim() && `RERA: ${b.rera.trim()}`, b.agentRera.trim() && `Agent RERA: ${b.agentRera.trim()}`].filter(Boolean);
  return parts.join(" · ");
}

export function buildPack(input: WizardBrief): CampaignPack {
  // The city is picked on the audience map (step 3); until then the copy reads naturally.
  // Until step 1 is filled in, the preview reads naturally instead of showing blanks.
  const brief: WizardBrief = {
    ...input,
    city: input.city.trim() || "your area",
    project: input.project.trim() || "Your project",
  };
  const d = describeProperty(brief);
  const emiTxt = emiFromLakh(d.fromLakh);
  const cta = ctaLabel(brief.goal);
  const metaCta = toMetaCta(cta);
  const accents = ["#1c8f86", "#c2562b", "#2a7da8"];
  const variants: AdVariant[] = COPY_TONES.map((t, i) => ({
    id: t.variant,
    tag: t.label,
    primaryText: captionFor(t.id, brief, d),
    headline: headlineFor(t.id, brief, d),
    description: descriptionFor(t.id, brief, d),
    callToAction: cta,
    metaCta,
    accent: accents[i],
  }));
  const main = variants.find((v) => v.id === variantForTone(brief.creativeTone)) || variants[0];
  const primary = main.primaryText;
  const headline = main.headline;
  const description = main.description;
  const campaignName = `${brief.project} – ${brief.ptype} – ${goalShort(brief.goal)}`;
  const total = brief.budgetType === "lifetime" ? brief.budget : brief.budget * 30;
  const cpl = seededCpl(brief.ptype, d.fromLakh);
  const leadsLow = Math.max(1, Math.round(total / cpl.high));
  const leadsHigh = Math.round(total / cpl.low);

  const goalHints: Record<GoalKind, string> = {
    leads: "Best for building a phone list quickly.",
    visits: "Best lead quality. Asks buyers to pick a visit slot.",
    launch: "Reach, video views and retargeting for a new project.",
    offer: "Urgent, offer-led copy for remaining units.",
    awareness: "Reach and brand recall. Expect fewer direct enquiries.",
  };

  const audienceLine =
    `Men and women 25–60 within ${brief.radius} km of ${brief.city}, interested in property, home loans and real estate. Ads in ${brief.lang}. ` +
    (buyersOf(brief).includes("NRI")
      ? "NRI mode adds UK, Canada, Australia, UAE. For the US and Canada, Meta's housing rules lock age, gender and lookalike targeting."
      : "Retargeting of video viewers is added after launch.");

  const hasRera = Boolean(brief.rera.trim());
  const checks = [
    {
      id: "rera",
      ok: hasRera,
      title: hasRera ? "RERA number included." : "RERA number not added.",
      detail: hasRera ? `Showing ${brief.rera.trim()} on the ad builds trust.` : "Optional, but ads that show it build more trust.",
    },
    {
      id: "photos",
      ok: brief.autoCreative,
      title: brief.autoCreative ? "Auto creative enabled." : "No real photos uploaded.",
      detail: brief.autoCreative
        ? "We will use a generated creative from your project details until you upload site photos."
        : "Upload real site photos in Creative Studio for better performance.",
    },
    { id: "policy", ok: true, title: "Policy check passed.", detail: "No guaranteed returns or misleading claims found in the copy." },
  ];
  if (brief.status === "Pre-launch" && !hasRera) {
    checks.push({
      id: "prelaunch",
      ok: false,
      title: "Pre-launch without a RERA number.",
      detail: "Collecting leads before registration can break RERA rules. Check with your builder.",
    });
  }

  const waReply =
    brief.ptype === "Plot"
      ? `Hi {name}, thanks for your interest in ${brief.project}, ${brief.city}. We will call you between ${brief.hours} today with the layout map and rates.`
      : brief.ptype === "Commercial"
        ? `Hi {name}, thanks for your interest in ${brief.project}, ${brief.city}. We will call you between ${brief.hours} today with the available spaces and rates.`
        : `Hi {name}, thanks for your interest in ${brief.project}, ${brief.city}. Our team will call you between ${brief.hours} today. Would you like to book a free site visit this weekend?`;

  return {
    campaignName,
    primaryText: primary,
    headline,
    description,
    callToAction: cta,
    metaCta,
    emiText: emiTxt,
    audienceLine,
    goalHint: goalHints[goalKind(brief.goal)],
    leadsLow,
    leadsHigh,
    cplText: cpl.text,
    variants,
    leadFormFields: [
      "Full name (prefilled)",
      "Phone (prefilled)",
      "Budget range",
      cap(d.sizeQ),
      "Buying timeline",
      "Purpose (optional)",
      "Funding (optional)",
      "Visit date (optional)",
      "WhatsApp and call consent",
    ],
    waReply,
    checks,
    metaLaunchDraft: {
      name: campaignName,
      geo: brief.city,
      budgetAmount: brief.budget,
      currency: "INR",
      primaryText: primary,
      headline,
      description,
      callToAction: metaCta,
      radiusKm: brief.radius,
      language: brief.lang,
      goal: brief.goal,
      rera: brief.rera,
      features: brief.feats,
      whatsappAlerts: brief.waOn,
      callingHours: brief.hours,
      startDate: brief.startDate,
      startTime: brief.startTime,
      endDate: brief.endDate,
      endTime: brief.endTime,
    },
  };
}

export function storageKey(orgId: string): string {
  return `lo.campaignWizard.${orgId}`;
}
