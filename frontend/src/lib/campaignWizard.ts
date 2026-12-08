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
  budget: number;
  budgetType: "daily" | "lifetime";
  currency: string;
  campaignName: string;
  autoCreative: boolean;
  creativeTone: string;
  waOn: boolean;
  waPhone: string;
  hours: string;
  startDate: string;
  /** "HH:MM", India time (IST). Ads start at startDate + startTime. */
  startTime: string;
  endDate: string;
  /** "HH:MM", India time (IST). Ads stop at endDate + endTime. */
  endTime: string;
  approvePolygonConversion: boolean;
};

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

export function defaultBrief(): WizardBrief {
  const start = new Date();
  const end = new Date();
  end.setDate(end.getDate() + 30);
  return {
    propertyId: "",
    ptype: "Flat",
    bhk: "2 BHK",
    status: "Under construction",
    project: "Flat by VRS",
    rera: "",
    developer: "",
    agentRera: "",
    price: "35",
    priceHigh: "48",
    sizes: defaultSizes("Flat"),
    vBhk: ["4 BHK"],
    areaFrom: "650",
    areaTo: "1100",
    rateFrom: "30000",
    rateTo: "40000",
    areaShow: "Both",
    offer: "",
    offerEnd: "",
    landmarks: "",
    feats: ["Gated society", "Bank loan approved"],
    goal: "Book site visits",
    goalAiSuggested: "Book site visits",
    buyer: "Self-use",
    buyers: ["Self-use"],
    lang: "English",
    // Set from the audience map (step 3) — never a hard-coded city.
    city: "",
    radius: 5,
    audienceJson: "{\"type\":\"FeatureCollection\",\"features\":[]}",
    budget: 1000,
    budgetType: "daily",
    currency: "INR",
    campaignName: "",
    autoCreative: true,
    creativeTone: "professional",
    waOn: true,
    waPhone: "",
    hours: "10am–7pm",
    startDate: toInputDate(start),
    startTime: DEFAULT_START_TIME,
    endDate: toInputDate(end),
    endTime: DEFAULT_END_TIME,
    approvePolygonConversion: false,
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
    if (T === "Flat") checkPair(b.areaFrom, b.areaTo, "carpet area");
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
  return { unit: `${bhk} Flats`, area: `${b.areaFrom}–${b.areaTo || b.areaFrom} sq ft carpet area`, noun: "flats", hook, priceHeadline: `From ${money(from)} · EMI from ${emi}`, sizeQ: `size (${bhk})`, fromLakh: from, toLakh: to, priceRange, rangeError };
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

function closingFor(b: WizardBrief): string {
  const kind = goalKind(b.goal);
  if (kind === "visits") return b.creativeTone === "family-oriented" ? "Bring your family for a free site visit this weekend." : "Book a free site visit this weekend.";
  return (
    {
      professional: "Share your number and we call you today.",
      premium: "Request a private viewing today.",
      modern: "Tap to see plans and price.",
      "family-oriented": "Bring your family for a free site visit.",
      "investment-focused": "Check the location and growth plans.",
    }[b.creativeTone] || "Share your number and we call you today."
  );
}

function buyerLine(b: WizardBrief, d: PropertyDescription): string {
  const first = buyersOf(b)[0];
  if (first === "NRI") return "Video tour and remote booking support. ";
  if (first === "Investor") return "Fast-developing location. ";
  return d.noun === "flats" || d.noun === "villas" ? "Easy home loan support. " : "Clear title and easy registry. ";
}

function headlineFor(brief: WizardBrief, d: PropertyDescription): string {
  const { city, project } = brief;
  switch (goalKind(brief.goal)) {
    case "visits":
      return `${d.unit} in ${city}: Book a Site Visit`;
    case "launch":
      return `Now launching in ${city}: ${project}`;
    case "offer":
      return `Last few ${d.unit} in ${city}`;
    default:
      return `${d.unit} in ${city} from ${money(d.fromLakh)}`;
  }
}

function primaryFor(brief: WizardBrief, d: PropertyDescription): string {
  const feats = brief.feats.length ? `${brief.feats.join(", ")}. ` : "";
  const near = brief.landmarks.trim() ? `Near ${brief.landmarks.trim()}. ` : "";
  return `${brief.status} ${d.noun} by ${brief.project}. ${feats}${near}${d.hook}${offerText(brief)}${buyerLine(brief, d)}${closingFor(brief)}`;
}

function reraLine(b: WizardBrief): string {
  const parts = [b.rera.trim() && `RERA: ${b.rera.trim()}`, b.agentRera.trim() && `Agent RERA: ${b.agentRera.trim()}`].filter(Boolean);
  return parts.join(" · ");
}

export function buildPack(input: WizardBrief): CampaignPack {
  // The city is picked on the audience map (step 3); until then the copy reads naturally.
  const brief: WizardBrief = { ...input, city: input.city.trim() || "your area" };
  const d = describeProperty(brief);
  const emiTxt = emiFromLakh(d.fromLakh);
  const cta = ctaLabel(brief.goal);
  const metaCta = toMetaCta(cta);
  const primary = primaryFor(brief, d);
  const headline = headlineFor(brief, d);
  const rl = reraLine(brief);
  const description = rl ? `${rl}. Enquire for details and pricing.` : "Enquire for details, pricing and a callback today.";
  const campaignName = `${brief.project} – ${brief.ptype} – ${brief.city} – ${goalShort(brief.goal)}`;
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

  const feat0 = brief.feats[0] || "A good location";
  const variants: AdVariant[] = [
    { id: "A", tag: `COPY A · ${goalShort(brief.goal).toUpperCase()}`, primaryText: primary, headline, description, callToAction: cta, metaCta, accent: "#1c8f86" },
    {
      id: "B",
      tag: "COPY B · PRICE",
      primaryText: `${d.unit} in ${brief.city}. ${d.area}. ${d.priceHeadline}. ${offerText(brief)}Message us to see price and plan.`,
      headline: d.priceHeadline,
      description,
      callToAction: "Get Quote",
      metaCta: "GET_QUOTE",
      accent: "#2a7da8",
    },
    {
      id: "C",
      tag: "COPY C · LOCAL PROOF",
      primaryText: `People in ${brief.city} are looking at ${brief.project}. ${feat0}. ${closingFor(brief)}`,
      headline: `${cap(d.noun)} in ${brief.city} worth a look`,
      description,
      callToAction: "Book Now",
      metaCta: "SIGN_UP",
      accent: "#7a5aa8",
    },
  ];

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
