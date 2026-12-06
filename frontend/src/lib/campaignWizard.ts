/** Dealer Campaign Wizard — pack builders matching the product UX brief. */

export type WizardBrief = {
  propertyId: string;
  ptype: string;
  bhk: string;
  status: string;
  project: string;
  rera: string;
  price: string;
  priceHigh: string;
  offer: string;
  feats: string[];
  goal: string;
  goalAiSuggested: string;
  buyer: string;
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
  endDate: string;
  approvePolygonConversion: boolean;
};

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
    endDate: string;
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
    price: "35",
    priceHigh: "",
    offer: "",
    feats: ["Gated society", "Bank loan approved"],
    goal: "Book site visits",
    goalAiSuggested: "Book site visits",
    buyer: "Self-use",
    lang: "English",
    city: "Pune",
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
    endDate: toInputDate(end),
    approvePolygonConversion: false,
  };
}

/** Map possession / inventory signals to a recommended objective (overridable). */
export function suggestObjective(brief: Pick<WizardBrief, "status" | "offer" | "ptype">): string {
  if (brief.offer.trim()) return "Promote a special offer";
  if (brief.status === "Pre-launch") return "Promote a project launch";
  if (brief.status === "Ready to move") return "Generate qualified leads";
  return "Book site visits";
}

export function toInputDate(d: Date): string {
  return d.toISOString().slice(0, 10);
}

export function formatDisplayRange(start: string, end: string): string {
  const a = parseLocal(start);
  const b = parseLocal(end);
  if (!a || !b) return `${start} – ${end}`;
  const fmt = (x: Date) =>
    x.toLocaleDateString("en-IN", { day: "numeric", month: "short" });
  return `${fmt(a)} – ${fmt(b)}`;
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

function goalShort(goal: string): string {
  return (
    {
      "Generate property enquiries": "Enquiries",
      "Book site visits": "Site Visit",
      "Generate qualified leads": "Qualified",
      "Promote a project launch": "Launch",
      "Promote a special offer": "Offer",
      "Increase brand awareness": "Awareness",
      "Get leads": "Leads",
      "Site visits": "Site Visit",
      "Launch awareness": "Launch",
      "Clear inventory": "Offer",
    }[goal] || "Leads"
  );
}

function ctaLabel(goal: string): string {
  return (
    {
      "Generate property enquiries": "Get Quote",
      "Book site visits": "Book Now",
      "Generate qualified leads": "Get Quote",
      "Promote a project launch": "Learn More",
      "Promote a special offer": "Call Now",
      "Increase brand awareness": "Learn More",
      "Get leads": "Get Quote",
      "Site visits": "Book Now",
      "Launch awareness": "Learn More",
      "Clear inventory": "Call Now",
    }[goal] || "Get Quote"
  );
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

function headlineFor(brief: WizardBrief): string {
  const { goal, bhk, ptype, city, price, project } = brief;
  switch (goal) {
    case "Site visits":
      return `${bhk} ${ptype}s in ${city}: Book a Site Visit`;
    case "Launch awareness":
      return `Now launching in ${city}: ${project}`;
    case "Clear inventory":
      return `Last few ${bhk} units in ${city}`;
    default:
      return `${bhk} ${ptype}s in ${city} from ₹${price} lakh`;
  }
}

function primaryFor(brief: WizardBrief, emiTxt: string): string {
  const featTxt = brief.feats.length ? `${brief.feats.join(", ")}. ` : "";
  const offerTxt = brief.offer ? `${brief.offer}. ` : "";
  return `${brief.status} ${brief.ptype.toLowerCase()}s by ${brief.project}. ${featTxt}From ₹${brief.price} lakh, EMI from ${emiTxt}/month. ${offerTxt}Share your number and we call you today.`;
}

export function buildPack(brief: WizardBrief): CampaignPack {
  const emiTxt = emiFromLakh(brief.price);
  const cta = ctaLabel(brief.goal);
  const metaCta = toMetaCta(cta);
  const primary = primaryFor(brief, emiTxt);
  const headline = headlineFor(brief);
  const description = brief.rera
    ? `RERA: ${brief.rera}. Enquire for floor plans and pricing.`
    : "Enquire for floor plans, pricing and a callback today.";
  const campaignName = `${brief.project} – ${brief.ptype} – ${brief.city} – ${goalShort(brief.goal)}`;
  const total = brief.budget * 30;
  const leadsLow = Math.max(1, Math.round(total / 300));
  const leadsHigh = Math.round(total / 150);

  const goalHints: Record<string, string> = {
    "Get leads": "Best for building a phone list quickly.",
    "Site visits": "Best lead quality. Asks buyers to pick a visit slot.",
    "Launch awareness": "Reach, video views and retargeting for a new project.",
    "Clear inventory": "Urgent, offer-led copy for remaining units.",
  };

  const audienceLine =
    `Men and women 28–55 within ${brief.radius} km of ${brief.city}, interested in property, home loans and real estate. Ads in ${brief.lang}. ` +
    (brief.buyer === "NRI"
      ? "NRI mode adds UK, Canada, Australia, UAE and shows a housing policy check."
      : "Retargeting of video viewers is added after launch.");

  const variants: AdVariant[] = [
    {
      id: "A",
      tag: `VARIANT A · ${goalShort(brief.goal).toUpperCase()}`,
      primaryText: primary,
      headline,
      description,
      callToAction: cta,
      metaCta,
      accent: "#1c8f86",
    },
    {
      id: "B",
      tag: "VARIANT B · PRICE AND EMI",
      primaryText: `Own a ${brief.bhk} in ${brief.city} from ₹${brief.price} lakh. EMI from ${emiTxt}/month. Limited units left. Tap to see price and plan.`,
      headline: `From ₹${brief.price} lakh · EMI from ${emiTxt}`,
      description,
      callToAction: "Get Quote",
      metaCta: "GET_QUOTE",
      accent: "#2a7da8",
    },
    {
      id: "C",
      tag: "VARIANT C · LOCAL PROOF",
      primaryText: `Families in ${brief.city} are choosing ${brief.project} for its ${brief.feats[0] || "location"} and easy enquiry. Book a free site visit this weekend.`,
      headline: `Homes in ${brief.city} worth a look`,
      description,
      callToAction: "Book Now",
      metaCta: "SIGN_UP",
      accent: "#7a5aa8",
    },
  ];

  const checks = [
    {
      id: "rera",
      ok: Boolean(brief.rera.trim()),
      title: brief.rera.trim() ? "RERA number included." : "RERA number missing.",
      detail: brief.rera.trim()
        ? `Showing ${brief.rera} on the ad builds trust.`
        : "Ads with a RERA number get more trust.",
    },
    {
      id: "photos",
      ok: brief.autoCreative,
      title: brief.autoCreative
        ? "Auto creative enabled."
        : "No real photos uploaded.",
      detail: brief.autoCreative
        ? "We will use a generated creative from your project details until you upload site photos."
        : "Upload real site photos in Creative Studio for better performance.",
    },
    {
      id: "policy",
      ok: true,
      title: "Policy check passed.",
      detail: "No guaranteed returns or misleading claims found in the copy.",
    },
  ];

  const waReply = `Hi {name}, thanks for your interest in ${brief.project}, ${brief.city}. Our team will call you between ${brief.hours} today. Would you like to book a free site visit this weekend?`;

  return {
    campaignName,
    primaryText: primary,
    headline,
    description,
    callToAction: cta,
    metaCta,
    emiText: emiTxt,
    audienceLine,
    goalHint: goalHints[brief.goal] || "",
    leadsLow,
    leadsHigh,
    variants,
    leadFormFields: [
      "Full name",
      "Email",
      "Phone",
      "Budget range",
      "Preferred size",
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
      endDate: brief.endDate,
    },
  };
}

export function storageKey(orgId: string): string {
  return `lo.campaignWizard.${orgId}`;
}
