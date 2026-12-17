/**
 * Creative Studio → Campaign Wizard handoff.
 *
 * Approved Studio assets are exported into lo_media_assets via the backend, then the Wizard
 * publishes with the existing creativeMediaId / MetaLaunchService path (no second Meta publisher).
 */
import { api, ApiError } from "@/lib/api";
import type { CreativeChoice, CreativeMedia, MediaKind } from "@/lib/creativeMedia";
import { defaultCreativeChoice } from "@/lib/creativeMedia";

export type StudioExportResult = {
  mediaId: string;
  mediaType: MediaKind;
  mode: string;
  note?: string;
};

export type StudioWizardHandoff = {
  studioAssetId: string;
  mediaId: string;
  mediaType: MediaKind;
  propertyId?: string;
  campaignId?: string;
  assetName?: string;
  exportedAt: string;
};

export function handoffStorageKey(orgId: string): string {
  return `lo-studio-wizard-handoff:${orgId}`;
}

export function canExportStudioAsset(status: string | undefined | null): boolean {
  return (status || "").toLowerCase() === "approved";
}

export function mediaKindFromStudio(mediaKind: string | undefined | null): MediaKind {
  const k = (mediaKind || "").toLowerCase();
  if (k.includes("video") || k === "presenter_video") return "video";
  return "image";
}

export function creativeFromStudioExport(opts: {
  mediaId: string;
  mediaType: MediaKind;
  studioAssetId: string;
  fileName?: string;
}): CreativeMedia {
  const video = opts.mediaType === "video";
  return {
    kind: opts.mediaType,
    mediaId: opts.mediaId,
    contentType: video ? "video/mp4" : "image/png",
    fileName: opts.fileName || (video ? "studio-video.mp4" : "studio-image.png"),
    sizeBytes: 0,
    studioAssetId: opts.studioAssetId,
  };
}

export function applyStudioHandoffToChoice(
  handoff: StudioWizardHandoff,
  base: CreativeChoice = defaultCreativeChoice(),
): CreativeChoice {
  return {
    ...base,
    mode: "upload",
    mediaKind: handoff.mediaType,
    media: creativeFromStudioExport({
      mediaId: handoff.mediaId,
      mediaType: handoff.mediaType,
      studioAssetId: handoff.studioAssetId,
      fileName: handoff.assetName,
    }),
  };
}

/** Body fragment for campaign-wizard/launch — prefers exported mediaId; studioAssetId is provenance/fallback. */
export function launchCreativePayload(
  media: CreativeMedia | null | undefined,
  placementMode: CreativeChoice["placementMode"] = "all",
): Record<string, string | string[]> | undefined {
  if (!media?.mediaId && !media?.studioAssetId) return undefined;
  const out: Record<string, string | string[]> = {
    mode: "upload",
    mediaType: media.kind || "image",
    placementMode: media.kind === "video" ? placementMode : "all",
  };
  if (media.mediaId) out.mediaId = media.mediaId;
  if (media.thumbnailId) out.thumbnailId = media.thumbnailId;
  if (media.studioAssetId) out.studioAssetId = media.studioAssetId;
  // Photo designs Meta tests (one ad each) and their 9:16 Stories versions.
  if (media.kind === "image" && media.alternateIds?.length) out.alternateMediaIds = media.alternateIds;
  if (media.kind === "image" && media.storyIds?.some(Boolean)) out.storyMediaIds = media.storyIds;
  return out;
}

export function writeStudioHandoff(orgId: string, handoff: StudioWizardHandoff): void {
  if (typeof sessionStorage === "undefined") return;
  sessionStorage.setItem(handoffStorageKey(orgId), JSON.stringify(handoff));
}

export function readStudioHandoff(orgId: string): StudioWizardHandoff | null {
  if (typeof sessionStorage === "undefined") return null;
  try {
    const raw = sessionStorage.getItem(handoffStorageKey(orgId));
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<StudioWizardHandoff>;
    if (!parsed.studioAssetId || !parsed.mediaId) return null;
    const mediaType: MediaKind = parsed.mediaType === "video" ? "video" : "image";
    return {
      studioAssetId: String(parsed.studioAssetId),
      mediaId: String(parsed.mediaId),
      mediaType,
      propertyId: parsed.propertyId ? String(parsed.propertyId) : undefined,
      campaignId: parsed.campaignId ? String(parsed.campaignId) : undefined,
      assetName: parsed.assetName ? String(parsed.assetName) : undefined,
      exportedAt: String(parsed.exportedAt || new Date().toISOString()),
    };
  } catch {
    return null;
  }
}

export function clearStudioHandoff(orgId: string): void {
  if (typeof sessionStorage === "undefined") return;
  sessionStorage.removeItem(handoffStorageKey(orgId));
}

export async function exportStudioAssetToWizard(opts: {
  orgId: string;
  token: string;
  assetId: string;
}): Promise<StudioExportResult> {
  const res = await api<{
    mediaId?: string;
    mediaType?: string;
    mode?: string;
    note?: string;
  }>(`/api/v1/orgs/${opts.orgId}/creative-studio/assets/${opts.assetId}/export-wizard-media`, {
    method: "POST",
    token: opts.token,
    body: {},
  });
  const mediaId = String(res.mediaId || "");
  if (!mediaId) {
    throw new ApiError(502, "Export incomplete", "Studio export did not return a mediaId");
  }
  const mediaType: MediaKind = res.mediaType === "video" ? "video" : "image";
  return {
    mediaId,
    mediaType,
    mode: String(res.mode || "upload"),
    note: res.note,
  };
}

export function wizardUrlAfterExport(orgId: string): string {
  return `/app/${orgId}/wizard?new=1`;
}

export function exportBlockedReason(status: string | undefined | null): string | null {
  if (canExportStudioAsset(status)) return null;
  return "Approve this creative in Studio before sending it to the Campaign Wizard.";
}
