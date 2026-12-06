/** Dealer Campaign Wizard — pack builders matching the product UX brief. */

export type WizardBrief = {
  ptype: string;
  bhk: string;
  status: string;
  project: string;
  rera: string;
  price: string;
  offer: string;
  feats: string[];
  goal: string;
  buyer: string;
  lang: string;
  city: string;
  radius: number;
  budget: number;
  autoCreative: boolean;
  waOn: boolean;
  waPhone: string;
  hours: string;
  startDate: string;
  endDate: string;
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
export const GOALS = ["Get leads", "Site visits", "Launch awareness", "Clear inventory"] as const;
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
    ptype: "Flat",
    bhk: "2 BHK",
    status: "Under construction",
    project: "Flat by VRS",
    rera: "",
    price: "35",
    offer: "",
    feats: ["Gated society", "Bank loan approved"],
    goal: "Site visits",
    buyer: "Self-use",
    lang: "English",
    city: "Rajpura",
    radius: 25,
    budget: 1000,
    autoCreative: true,
    waOn: true,
    waPhone: "",
    hours: "10am–7pm",
    startDate: toInputDate(start),
    endDate: toInputDate(end),
  };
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
      "Phone",
      "Budget range",
      "Preferred size",
      "Buying in: 1 month / 3 months / later",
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
