/**
 * Campaign list helpers: search, sort and the totals bar (the plain-words version of Ads
 * Manager's "Results from N campaigns" row).
 */
import type { CampaignPhase } from "./campaignPhase";

export type ListRow = {
  c: { name: string; createdAt: string; geo?: string | null };
  s: { spend?: number | null; leads: number; funnel?: { siteVisits: number; deals: number } } | null;
  phase: CampaignPhase;
  demo: boolean;
};

export type SortKey = "newest" | "leads" | "spend" | "cpl";

export const SORTS: { id: SortKey; label: string }[] = [
  { id: "newest", label: "Newest first" },
  { id: "leads", label: "Most leads" },
  { id: "spend", label: "Most money spent" },
  { id: "cpl", label: "Cheapest lead" },
];

/** Matches the campaign name or area, ignoring case and extra spaces. */
export function searchRows<T extends ListRow>(rows: T[], query: string): T[] {
  const words = query.toLowerCase().split(/\s+/).filter(Boolean);
  if (!words.length) return rows;
  return rows.filter((r) => {
    const text = `${r.c.name} ${r.c.geo ?? ""}`.toLowerCase();
    return words.every((w) => text.includes(w));
  });
}

const leadsOf = (r: ListRow) => r.s?.leads ?? 0;
const spendOf = (r: ListRow) => r.s?.spend ?? 0;

/** Cost per lead, or null when there are no leads (or nothing spent) yet. */
export function costPerLead(r: ListRow): number | null {
  const l = leadsOf(r);
  const s = spendOf(r);
  return l > 0 && s > 0 ? s / l : null;
}

/** A sorted copy. "Cheapest lead" puts campaigns without leads last. */
export function sortRows<T extends ListRow>(rows: T[], key: SortKey): T[] {
  const newest = (a: T, b: T) => Date.parse(b.c.createdAt || "") - Date.parse(a.c.createdAt || "") || 0;
  const copy = [...rows];
  if (key === "leads") return copy.sort((a, b) => leadsOf(b) - leadsOf(a) || newest(a, b));
  if (key === "spend") return copy.sort((a, b) => spendOf(b) - spendOf(a) || newest(a, b));
  if (key === "cpl") {
    return copy.sort((a, b) => {
      const x = costPerLead(a);
      const y = costPerLead(b);
      if (x == null && y == null) return newest(a, b);
      if (x == null) return 1;
      if (y == null) return -1;
      return x - y || newest(a, b);
    });
  }
  return copy.sort(newest);
}

export type ListTotals = {
  spend: number;
  leads: number;
  costPerLead: number | null;
  siteVisits: number;
  costPerVisit: number | null;
  deals: number;
  costPerDeal: number | null;
  live: number;
  campaigns: number;
};

/** Totals across real (non-demo) campaigns. */
export function listTotals(rows: ListRow[]): ListTotals {
  const real = rows.filter((r) => !r.demo);
  const spend = real.reduce((a, r) => a + spendOf(r), 0);
  const leads = real.reduce((a, r) => a + leadsOf(r), 0);
  const siteVisits = real.reduce((a, r) => a + (r.s?.funnel?.siteVisits ?? 0), 0);
  const deals = real.reduce((a, r) => a + (r.s?.funnel?.deals ?? 0), 0);
  const each = (n: number) => (n > 0 && spend > 0 ? spend / n : null);
  return {
    spend,
    leads,
    costPerLead: each(leads),
    siteVisits,
    costPerVisit: each(siteVisits),
    deals,
    costPerDeal: each(deals),
    live: real.filter((r) => r.phase === "live").length,
    campaigns: real.length,
  };
}
