import type { LeadFunnel } from "./leadFunnel";

/** Campaign lifecycle as users see it (mirrors CampaignOverviewService on the backend). */
export type CampaignPhase = "not_live" | "in_review" | "live" | "paused" | "rejected" | "ended";

/** One row of GET /campaigns/overview → items[metaCampaignId]. */
export type CampaignSummary = {
  phase: CampaignPhase;
  /** Campaign name on Meta, when it was renamed in Ads Manager. */
  name?: string;
  /** True when read from Meta just now; false means LeadOrbit's saved copy. */
  live: boolean;
  leads: number;
  /** What happened to the leads afterwards (CRM stages). */
  funnel?: LeadFunnel;
  review?: "pending" | "approved" | "rejected" | null;
  reviewMessages?: string[];
  thumbnailUrl?: string | null;
  placements?: string[];
  /** Ad set targets Reels positions only (wizard "Reels only"). */
  reelsOnly?: boolean;
  startTime?: string | null;
  endTime?: string | null;
  budgetType?: "daily" | "lifetime";
  budgetAmount?: number | null;
  areaCount?: number;
  radiusKm?: number | null;
  spend?: number | null;
  impressions?: number | null;
  reach?: number | null;
  /** Meta inline link clicks. Null when Meta has not reported the metric. */
  linkClicks?: number | null;
  /** Cost per link click, in the campaign currency. */
  costPerLinkClick?: number | null;
  /** Meta results for this campaign's optimization goal. */
  results?: number | null;
  resultLabel?: string | null;
  costPerResult?: number | null;
};

/** A listing metric Meta has not reported yet. */
export const METRIC_EMPTY = "—";

export function formatCount(value: number | null | undefined): string {
  if (value == null || !Number.isFinite(value)) return METRIC_EMPTY;
  return value.toLocaleString("en-IN");
}

export function formatMetricMoney(amount: number | null | undefined, currency = "INR"): string {
  if (amount == null || !Number.isFinite(amount)) return METRIC_EMPTY;
  return formatMoney(amount, currency);
}

export function budgetMetricLabel(
  amount: number | null | undefined,
  budgetType: "daily" | "lifetime" | undefined,
  currency = "INR",
): string {
  if (amount == null || !Number.isFinite(amount)) return METRIC_EMPTY;
  return `${formatMoney(amount, currency)}${budgetType === "lifetime" ? " total" : "/day"}`;
}

export type CampaignOverview = {
  items: Record<string, CampaignSummary>;
  live: boolean;
  instagram?: string | null;
  /** The connected Meta ad account (for "Open in Ads Manager"). */
  adAccountId?: string | null;
  warning?: string;
  /** Campaigns found deleted in Ads Manager and removed from LeadOrbit just now. */
  removed?: number;
  /** When these numbers were read from Meta (saved for up to 15 minutes). */
  cachedAt?: string;
  /** Meta couldn't be reached, so older saved numbers are shown. */
  staleWarning?: string;
};

type Tone = "neutral" | "success" | "warn" | "danger" | "info";

export const PHASES: Record<CampaignPhase, { label: string; tone: Tone; hint: string }> = {
  not_live: {
    label: "Not live yet",
    tone: "warn",
    hint: "Paused — nothing is spending. Review it, then go live.",
  },
  in_review: {
    label: "In Meta review",
    tone: "info",
    hint: "Switched on. Meta is reviewing it, usually within 24 hours.",
  },
  live: { label: "Live", tone: "success", hint: "Running and spending on Meta." },
  paused: { label: "Paused", tone: "neutral", hint: "Ran before; paused now — nothing is spending." },
  rejected: {
    label: "Rejected",
    tone: "danger",
    hint: "Meta rejected the ad. Fix the reasons and save to resubmit.",
  },
  ended: { label: "Ended", tone: "neutral", hint: "The end date has passed." },
};

export type PhaseFilter = "all" | "not_live" | "live" | "attention" | "ended";

export const FILTERS: { id: PhaseFilter; label: string }[] = [
  { id: "all", label: "All" },
  { id: "not_live", label: "Not live yet" },
  { id: "live", label: "Live" },
  { id: "attention", label: "Needs attention" },
  { id: "ended", label: "Paused & ended" },
];

export function matchesFilter(phase: CampaignPhase, filter: PhaseFilter): boolean {
  switch (filter) {
    case "all":
      return true;
    case "not_live":
      return phase === "not_live";
    case "live":
      return phase === "live" || phase === "in_review";
    case "attention":
      return phase === "rejected";
    case "ended":
      return phase === "paused" || phase === "ended";
  }
}

/** The one main button a card shows for its phase. */
export function primaryAction(phase: CampaignPhase): { label: string; style: "signal" | "ghost" | "danger" } {
  switch (phase) {
    case "not_live":
      return { label: "Review & go live", style: "signal" };
    case "rejected":
      return { label: "Fix & resubmit", style: "danger" };
    case "ended":
      return { label: "View results", style: "ghost" };
    default:
      return { label: "View & edit", style: "ghost" };
  }
}

/** "Facebook + Instagram" from Meta publisher platforms (empty = automatic placements). */
export function placementLabel(placements?: string[] | null, reelsOnly?: boolean): string {
  if (!placements || placements.length === 0) return "Automatic placements";
  const names = placements.map((p) =>
    p === "facebook" ? "Facebook" : p === "instagram" ? "Instagram" : p.replace(/_/g, " "),
  );
  return names.join(" + ") + (reelsOnly ? " Reels" : "");
}

export function formatMoney(amount: number | null | undefined, currency = "INR"): string {
  if (amount == null || !Number.isFinite(amount)) return "—";
  try {
    return new Intl.NumberFormat("en-IN", {
      style: "currency",
      currency,
      maximumFractionDigits: amount % 1 === 0 ? 0 : 2,
    }).format(amount);
  } catch {
    return `${currency} ${amount.toLocaleString()}`;
  }
}

export function formatDay(iso?: string | null): string {
  if (!iso) return "";
  const d = new Date(iso);
  return Number.isNaN(d.getTime()) ? "" : d.toLocaleDateString(undefined, { day: "numeric", month: "short" });
}

/** "15 Dec – 6 Jan", "From 15 Dec" or "" */
export function scheduleLabel(start?: string | null, end?: string | null): string {
  const s = formatDay(start);
  const e = formatDay(end);
  if (s && e) return `${s} – ${e}`;
  if (s) return `From ${s}`;
  if (e) return `Until ${e}`;
  return "";
}

/** "6 Jan 2027" — unambiguous across locales (unlike 6/1/2027). */
function longDay(d: Date): string {
  return d.toLocaleDateString(undefined, { day: "numeric", month: "short", year: "numeric" });
}

export type CheckStatus = "ok" | "warn" | "bad";
export type CheckItem = { id: string; label: string; detail: string; status: CheckStatus };

/** Inputs for the "Before you go live" checklist, taken from the campaign detail page. */
export type ChecklistInput = {
  hasText: boolean;
  hasMedia: boolean;
  areaCount: number;
  countries: number;
  radiusKm?: number | null;
  budgetAmount?: number | null;
  budgetLabel: string;
  startTime?: string | null;
  endTime?: string | null;
  placements?: string | null;
  instagram?: string | null;
  reviewState?: string | null;
  reviewMessages: number;
  unsavedChanges: boolean;
  now?: Date;
};

export function goLiveChecklist(i: ChecklistInput): CheckItem[] {
  const now = i.now ?? new Date();
  const end = i.endTime ? new Date(i.endTime) : null;
  const start = i.startTime ? new Date(i.startTime) : null;
  const items: CheckItem[] = [];

  items.push(
    i.unsavedChanges
      ? { id: "copy", label: "Ad text & photo", detail: "You have unsaved changes — save them to Meta first.", status: "bad" }
      : !i.hasText
        ? { id: "copy", label: "Ad text & photo", detail: "Ad text or headline is empty.", status: "bad" }
        : {
            id: "copy",
            label: "Ad text & photo",
            detail: i.hasMedia ? "Text, headline and media are set." : "Text is set. Media preview isn't available, but the ad has it.",
            status: "ok",
          },
  );

  items.push(
    i.areaCount > 0
      ? {
          id: "audience",
          label: "Audience & area",
          detail: `${i.areaCount} area${i.areaCount === 1 ? "" : "s"}${i.radiusKm ? `, ${i.radiusKm} km around` : ""}.`,
          status: "ok",
        }
      : i.countries > 0
        ? { id: "audience", label: "Audience & area", detail: "Whole country — consider narrowing to your city.", status: "warn" }
        : { id: "audience", label: "Audience & area", detail: "No area set.", status: "bad" },
  );

  if (!(i.budgetAmount != null && i.budgetAmount >= 1)) {
    items.push({ id: "budget", label: "Budget & dates", detail: "Budget is missing.", status: "bad" });
  } else if (end && end <= now) {
    items.push({
      id: "budget",
      label: "Budget & dates",
      detail: "The end date has already passed — set a later end date.",
      status: "bad",
    });
  } else {
    const startText =
      !start || start <= now ? "starts as soon as you go live" : `starts ${longDay(start)}`;
    items.push({
      id: "budget",
      label: "Budget & dates",
      detail: `${i.budgetLabel}, ${startText}${end ? `, ends ${longDay(end)}` : ", no end date"}.`,
      status: "ok",
    });
  }

  const onInstagram = /instagram/i.test(i.placements || "") || /automatic/i.test(i.placements || "");
  items.push(
    i.instagram && onInstagram
      ? { id: "instagram", label: "Instagram", detail: `Also runs on Instagram as @${i.instagram.replace(/^@/, "")}.`, status: "ok" }
      : {
          id: "instagram",
          label: "Instagram",
          detail: "Facebook only. Link Instagram in Integrations → Meta to run on both.",
          status: "warn",
        },
  );

  const r = (i.reviewState || "").toUpperCase();
  items.push(
    r === "DISAPPROVED" || r === "WITH_ISSUES" || i.reviewMessages > 0
      ? { id: "review", label: "Meta review", detail: "Meta flagged this ad — fix the feedback above and save.", status: "bad" }
      : r === "ACTIVE" || r === "PREAPPROVED"
        ? { id: "review", label: "Meta review", detail: "Approved by Meta.", status: "ok" }
        : {
            id: "review",
            label: "Meta review",
            detail: "Meta reviews the ad (usually within 24 hours); it starts after approval.",
            status: "ok",
          },
  );
  return items;
}

export function readyToGoLive(items: CheckItem[]): boolean {
  return items.every((c) => c.status !== "bad");
}
