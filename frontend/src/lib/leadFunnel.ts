/**
 * From ad to deal: what happened to a campaign's leads after they arrived, from CRM stages.
 * Meta only knows the lead; LeadOrbit knows who was called, who visited and who bought.
 */
export type LeadFunnel = { leads: number; contacted: number; siteVisits: number; deals: number };

export type FunnelStep = {
  key: keyof LeadFunnel;
  label: string;
  count: number;
  /** Money spent ÷ count, or null when there's nothing to divide. */
  costEach: number | null;
};

const LABELS: Record<keyof LeadFunnel, [string, string]> = {
  leads: ["lead", "leads"],
  contacted: ["talked to", "talked to"],
  siteVisits: ["site visit", "site visits"],
  deals: ["deal", "deals"],
};

export function plural(key: keyof LeadFunnel, n: number): string {
  return LABELS[key][n === 1 ? 0 : 1];
}

export function funnelSteps(f: LeadFunnel | null | undefined, spend: number | null | undefined): FunnelStep[] {
  const money = spend && spend > 0 ? spend : null;
  return (["leads", "contacted", "siteVisits", "deals"] as const).map((key) => {
    const count = f?.[key] ?? 0;
    return { key, label: plural(key, count), count, costEach: money != null && count > 0 ? money / count : null };
  });
}

/** True once the dealer has moved at least one lead past "new" in the CRM. */
export function hasFollowUp(f: LeadFunnel | null | undefined): boolean {
  return Boolean(f && (f.contacted > 0 || f.siteVisits > 0 || f.deals > 0));
}

/** "23 leads → 6 site visits → 1 deal" (steps with nothing yet are left out, except leads). */
export function funnelLine(f: LeadFunnel | null | undefined): string {
  if (!f) return "";
  const parts = [`${f.leads} ${plural("leads", f.leads)}`];
  if (f.siteVisits > 0) parts.push(`${f.siteVisits} ${plural("siteVisits", f.siteVisits)}`);
  else if (f.contacted > 0) parts.push(`${f.contacted} ${plural("contacted", f.contacted)}`);
  if (f.deals > 0) parts.push(`${f.deals} ${plural("deals", f.deals)}`);
  return parts.join(" → ");
}

/** The best "cost of one ___" to show: deal, else site visit, else lead. */
export function headlineCost(
  f: LeadFunnel | null | undefined,
  spend: number | null | undefined,
): { label: string; value: number } | null {
  if (!f || !spend || spend <= 0) return null;
  if (f.deals > 0) return { label: "per deal", value: spend / f.deals };
  if (f.siteVisits > 0) return { label: "per site visit", value: spend / f.siteVisits };
  if (f.leads > 0) return { label: "per lead", value: spend / f.leads };
  return null;
}
