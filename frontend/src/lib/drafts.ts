import type { DraftSummary } from "@/lib/types";

/** True when the draft has no meaningful wizard progress yet. */
export function isBlankDraft(d: DraftSummary): boolean {
  const title = (d.title || "").trim();
  const subtitle = (d.subtitle || "").trim();
  const propertyId = (d.propertyId || "").trim();
  const mediaKind = (d.mediaKind || "").trim();
  const step = Number.isFinite(d.step) ? d.step : 1;
  const untitled = !title || /^untitled(\s+campaign)?$/i.test(title);
  return step <= 1 && !propertyId && !mediaKind && !subtitle && untitled;
}

/**
 * Hide empty autosaved drafts so the drafts home / campaigns banner only shows
 * work the user has actually started. Returns [] when input is null/undefined.
 */
export function visibleDrafts(items?: DraftSummary[] | null): DraftSummary[] {
  if (!items?.length) return [];
  return items.filter((d) => !isBlankDraft(d));
}
