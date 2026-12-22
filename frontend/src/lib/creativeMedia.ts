/**
 * Campaign wizard creative — Option 1 "Upload my photo or video".
 *
 * Drafts persist asset ids (never URLs: signed links expire). Preview URLs are fetched fresh.
 */
import { ApiError, apiBase } from "@/lib/api";
import type { AdTextEdits } from "@/lib/adImage";

export type MediaKind = "image" | "video";
export type Placement = "feed_1_1" | "feed_4_5" | "feed_1_91" | "story_9_16";
export type CreativeMode = "upload" | "ai" | "template";
/** Where a video ad runs: everywhere (feeds, Stories, Reels) or Reels only. */
export type PlacementMode = "all" | "reels";

export type CreativeMedia = {
  kind: MediaKind;
  mediaId: string;
  contentType: string;
  fileName: string;
  sizeBytes: number;
  width?: number;
  height?: number;
  durationSec?: number;
  /** Cover frame captured in the browser (video only). */
  thumbnailId?: string;
  /** Provenance when media came from an approved Creative Studio export. */
  studioAssetId?: string;
  /** "Upload project photo": up to 2 more designs Meta tests alongside this one (one ad each). */
  alternateIds?: string[];
  /** 9:16 Stories versions, lined up with [this, ...alternateIds]; "" where there is none. */
  storyIds?: string[];
};

/** Keeps plain media ids only (drafts are user-editable JSON). */
function idList(raw: unknown, max: number, keepBlanks: boolean): string[] | undefined {
  if (!Array.isArray(raw)) return undefined;
  const out = raw
    .slice(0, max)
    .map((x) => (typeof x === "string" && /^[A-Za-z0-9_-]{1,64}$/.test(x) ? x : ""))
    .filter((x) => keepBlanks || x);
  return out.some(Boolean) ? out : undefined;
}

export type CreativeChoice = {
  mode: CreativeMode;
  mediaKind: MediaKind;
  media: CreativeMedia | null;
  placement: Placement;
  /** Video only; photos always run everywhere. */
  placementMode: PlacementMode;
  /** "Make my ad image": the user's own changes to the text on the image (kept with the draft). */
  imageText?: AdTextEdits;
};

export const PLACEMENTS: { id: Placement; label: string; ratio: number }[] = [
  { id: "feed_1_1", label: "Feed 1:1", ratio: 1 },
  { id: "feed_4_5", label: "Feed 4:5", ratio: 4 / 5 },
  { id: "feed_1_91", label: "Feed 1.91:1", ratio: 1.91 },
  { id: "story_9_16", label: "Story / Reel 9:16", ratio: 9 / 16 },
];

/**
 * Phone preview fit. Videos use contain so a vertical clip keeps its baked-in
 * headlines; photos keep cover, which is how feed ads are cropped.
 */
export function previewObjectFit(kind: MediaKind): "cover" | "contain" {
  return kind === "video" ? "contain" : "cover";
}

/**
 * Best preview frame for an uploaded file's shape: landscape → 1.91:1 (Meta's link-ad size),
 * tall → Story, portrait → 4:5, otherwise square.
 */
export function suggestPlacement(width?: number, height?: number): Placement {
  if (!width || !height) return "feed_1_1";
  const r = width / height;
  if (r > 1.5) return "feed_1_91";
  if (r < 0.65) return "story_9_16";
  if (r < 0.9) return "feed_4_5";
  return "feed_1_1";
}

export const IMAGE_MAX_BYTES = 15 * 1024 * 1024;
/** Server default (leadorbit.media.video-max-mb); the Supabase Free plan caps files at 50 MB. */
export const VIDEO_MAX_BYTES = 50 * 1024 * 1024;
export const IMAGE_MIN_WIDTH = 600;
export const IMAGE_RECOMMENDED_WIDTH = 1080;
export const VIDEO_RECOMMENDED_MAX_SEC = 60;
export const VIDEO_MAX_SEC = 240 * 60;

/** What Meta and our server take. Other photo formats are converted in the browser first (adImage.ts). */
export const IMAGE_TYPES = ["image/jpeg", "image/png"];
/** Photo formats we try to open and convert to JPG before upload. */
export const IMAGE_EXTENSIONS = ["jpg", "jpeg", "png", "webp", "heic", "heif", "gif", "bmp", "avif", "tif", "tiff"];
/** Biggest photo we try to fix in the browser; the converted result must still fit 15 MB. */
export const IMAGE_RAW_MAX_BYTES = 40 * 1024 * 1024;

/** True for files we will try to open, even if they aren't JPG/PNG yet. */
export function looksLikeImage(file: Pick<File, "type" | "name">): boolean {
  if ((file.type || "").toLowerCase().startsWith("image/")) return true;
  return IMAGE_EXTENSIONS.includes(file.name.toLowerCase().split(".").pop() || "");
}
export const VIDEO_TYPES = ["video/mp4", "video/quicktime"];
export const ACCEPT: Record<MediaKind, string> = {
  image: "image/*,.jpg,.jpeg,.png,.webp,.heic,.heif",
  video: ".mp4,.mov,video/mp4,video/quicktime",
};

export function defaultCreativeChoice(): CreativeChoice {
  // New campaigns start with "upload a project photo, we design the ad" (Make my ad image).
  return { mode: "template", mediaKind: "image", media: null, placement: "feed_4_5", placementMode: "all" };
}

/** Restores a choice from draft JSON, tolerating older drafts and partial data. */
export function parseCreativeChoice(raw: unknown): CreativeChoice {
  const base = defaultCreativeChoice();
  if (!raw || typeof raw !== "object") return base;
  const r = raw as Partial<CreativeChoice>;
  const mediaKind: MediaKind = r.mediaKind === "video" ? "video" : "image";
  const placement = PLACEMENTS.some((p) => p.id === r.placement) ? (r.placement as Placement) : base.placement;
  const m = r.media as Partial<CreativeMedia> | null | undefined;
  const media =
    m && typeof m.mediaId === "string" && m.mediaId && (m.kind === "image" || m.kind === "video")
      ? ({
          kind: m.kind,
          mediaId: m.mediaId,
          contentType: String(m.contentType || ""),
          fileName: String(m.fileName || ""),
          sizeBytes: Number(m.sizeBytes) || 0,
          width: m.width,
          height: m.height,
          durationSec: m.durationSec,
          thumbnailId: m.thumbnailId,
          studioAssetId:
            typeof m.studioAssetId === "string" && m.studioAssetId ? m.studioAssetId : undefined,
          ...(m.kind === "image" && idList(m.alternateIds, 2, false) ? { alternateIds: idList(m.alternateIds, 2, false) } : {}),
          ...(m.kind === "image" && idList(m.storyIds, 3, true) ? { storyIds: idList(m.storyIds, 3, true) } : {}),
        } satisfies CreativeMedia)
      : null;
  const placementMode: PlacementMode = r.placementMode === "reels" ? "reels" : "all";
  // "template" = Make my ad image. Drafts saved with an upload keep it; AI mode isn't available
  // yet, so it falls back to upload. Nothing saved → the default.
  const mode: CreativeMode =
    r.mode === "template" ? "template" : r.mode === "upload" || r.mode === "ai" || media ? "upload" : base.mode;
  // Field values are clipped again when drawn (applyTextEdits), so a shallow check is enough here.
  const imageText =
    r.imageText && typeof r.imageText === "object" && !Array.isArray(r.imageText) ? (r.imageText as AdTextEdits) : undefined;
  return { mode, mediaKind: media ? media.kind : mediaKind, media, placement, placementMode, ...(imageText ? { imageText } : {}) };
}

export function formatBytes(n: number): string {
  if (!Number.isFinite(n) || n <= 0) return "0 KB";
  if (n < 1024 * 1024) return `${Math.max(1, Math.round(n / 1024))} KB`;
  return `${(n / (1024 * 1024)).toFixed(n < 10 * 1024 * 1024 ? 1 : 0)} MB`;
}

export function formatDuration(sec: number): string {
  const s = Math.max(0, Math.round(sec));
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`;
}

export function typeOf(file: Pick<File, "type" | "name">): string {
  if (file.type) return file.type.toLowerCase();
  const ext = file.name.toLowerCase().split(".").pop() || "";
  return (
    { jpg: "image/jpeg", jpeg: "image/jpeg", png: "image/png", mp4: "video/mp4", mov: "video/quicktime" }[ext] ||
    ""
  );
}

/** Fast checks before reading the file. Returns an error message, or null when OK. */
export function validateFileBasic(file: Pick<File, "type" | "name" | "size">, kind: MediaKind): string | null {
  const t = typeOf(file);
  if (kind === "image") {
    if (!looksLikeImage(file)) return "Upload a photo (JPG, PNG, WebP or an iPhone photo).";
    if (file.size > IMAGE_RAW_MAX_BYTES) return `Photo is ${formatBytes(file.size)}. The limit is 40 MB.`;
  } else {
    if (!VIDEO_TYPES.includes(t)) return "Upload an MP4 or MOV video.";
    if (file.size > VIDEO_MAX_BYTES)
      return `Video is ${formatBytes(file.size)}. The limit is ${formatBytes(VIDEO_MAX_BYTES)} — export it at 1080p or trim it first.`;
  }
  if (file.size === 0) return "This file is empty.";
  return null;
}

/** Blocking problems found after reading dimensions / duration. */
export function validateProbed(kind: MediaKind, p: { width: number; height: number; durationSec?: number }): string | null {
  if (kind === "image" && Math.min(p.width, p.height) < IMAGE_MIN_WIDTH) {
    return `This photo is too small (${p.width}×${p.height}px). Meta needs at least ${IMAGE_MIN_WIDTH}px on each side. Use the original photo from your phone or camera, not a thumbnail or forwarded copy.`;
  }
  if (kind === "video" && p.durationSec !== undefined && p.durationSec > VIDEO_MAX_SEC) {
    return "Video is longer than Meta's 240-minute limit.";
  }
  return null;
}

/** Non-blocking advice shown under the upload (Reels rules: see metaReels.ts). */
export function mediaWarnings(
  m: Pick<CreativeMedia, "kind" | "width" | "height" | "durationSec">,
  placement: Placement,
): string[] {
  const out: string[] = [];
  const w = m.width || 0;
  const h = m.height || 0;
  if (m.kind === "image" && w && w < IMAGE_RECOMMENDED_WIDTH) {
    out.push(`Image is ${w}px wide — 1080px or more looks sharper on phones.`);
  }
  if (m.kind === "video" && m.durationSec && m.durationSec > VIDEO_RECOMMENDED_MAX_SEC) {
    out.push(`Video is ${formatDuration(m.durationSec)} long. 15–60 seconds performs best.`);
  }
  if (w && h) {
    const target = PLACEMENTS.find((p) => p.id === placement)?.ratio ?? 1;
    const ratio = w / h;
    if (Math.abs(ratio - target) / target > 0.25) {
      out.push(
        placement === "story_9_16"
          ? "This file isn't vertical, so Stories will crop or letterbox it."
          : "Meta will crop this file to fit the feed. Check the preview.",
      );
    }
  }
  return out;
}

export async function probeImage(file: Blob): Promise<{ width: number; height: number }> {
  const url = URL.createObjectURL(file);
  try {
    const img = new Image();
    img.decoding = "async";
    await new Promise<void>((resolve, reject) => {
      img.onload = () => resolve();
      img.onerror = () => reject(new Error("unreadable"));
      img.src = url;
    });
    return { width: img.naturalWidth, height: img.naturalHeight };
  } catch {
    throw new Error("This image could not be read. Try exporting it again as JPG.");
  } finally {
    URL.revokeObjectURL(url);
  }
}

/**
 * Reads video size/duration and captures a JPEG cover frame (Meta requires a video thumbnail).
 * Browsers that can't decode the codec (e.g. some iPhone HEVC .mov on Chrome) return
 * `playable: false`; the upload still proceeds and Meta generates the thumbnail instead.
 */
export async function probeVideo(
  file: Blob,
): Promise<{ width: number; height: number; durationSec: number; thumbnail: Blob | null; playable: boolean }> {
  const url = URL.createObjectURL(file);
  const video = document.createElement("video");
  video.muted = true;
  video.playsInline = true;
  video.preload = "auto";
  try {
    await new Promise<void>((resolve, reject) => {
      video.onloadedmetadata = () => resolve();
      video.onerror = () => reject(new Error("decode"));
      video.src = url;
    });
    const durationSec = Number.isFinite(video.duration) ? video.duration : 0;
    const width = video.videoWidth;
    const height = video.videoHeight;
    let thumbnail: Blob | null = null;
    if (width && height) {
      video.currentTime = Math.min(1, durationSec / 3 || 0);
      await new Promise<void>((resolve) => {
        const done = () => resolve();
        video.onseeked = done;
        setTimeout(done, 3000);
      });
      const scale = Math.min(1, 1280 / Math.max(width, height));
      const canvas = document.createElement("canvas");
      canvas.width = Math.round(width * scale);
      canvas.height = Math.round(height * scale);
      canvas.getContext("2d")?.drawImage(video, 0, 0, canvas.width, canvas.height);
      thumbnail = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, "image/jpeg", 0.85));
    }
    return { width, height, durationSec, thumbnail, playable: Boolean(width && height) };
  } catch {
    return { width: 0, height: 0, durationSec: 0, thumbnail: null, playable: false };
  } finally {
    video.removeAttribute("src");
    video.load();
    URL.revokeObjectURL(url);
  }
}

export type UploadedMedia = {
  id: string;
  kind: "image" | "video" | "thumbnail";
  contentType: string;
  sizeBytes: number;
  fileName: string;
  url: string;
};

/** Signed links from the local dev backend are API-relative; Supabase links are absolute. */
export function resolveMediaUrl(url: string): string {
  return url.startsWith("/") ? `${apiBase()}${url}` : url;
}

/** Multipart upload with progress (fetch has no upload progress). */
export function uploadCreativeMedia(opts: {
  orgId: string;
  token: string;
  file: Blob;
  fileName: string;
  kind: "image" | "video" | "thumbnail";
  propertyId?: string;
  onProgress?: (fraction: number) => void;
  signal?: AbortSignal;
}): Promise<UploadedMedia> {
  return new Promise((resolve, reject) => {
    const form = new FormData();
    form.append("file", opts.file, opts.fileName);
    form.append("kind", opts.kind);
    if (opts.propertyId) form.append("propertyId", opts.propertyId);
    const xhr = new XMLHttpRequest();
    xhr.open("POST", `${apiBase()}/api/v1/orgs/${opts.orgId}/creative-media`);
    xhr.setRequestHeader("Authorization", `Bearer ${opts.token}`);
    xhr.timeout = 10 * 60 * 1000;
    xhr.upload.onprogress = (e) => {
      if (e.lengthComputable) opts.onProgress?.(e.loaded / e.total);
    };
    xhr.onload = () => {
      let data: Record<string, unknown> = {};
      try {
        data = JSON.parse(xhr.responseText || "{}");
      } catch {
        /* non-JSON error page */
      }
      if (xhr.status >= 200 && xhr.status < 300) {
        resolve({ ...(data as UploadedMedia), url: resolveMediaUrl(String(data.url || "")) });
      } else {
        const detail =
          xhr.status === 413
            ? "File is too large for the server."
            : String(data.detail || data.message || "Upload failed. Try again.");
        reject(new ApiError(xhr.status, String(data.title || "Upload failed"), detail));
      }
    };
    xhr.onerror = () => reject(new ApiError(0, "Network error", "Upload failed — check your connection."));
    xhr.ontimeout = () => reject(new ApiError(408, "Timeout", "Upload timed out. Try a smaller file."));
    xhr.onabort = () => reject(new ApiError(499, "Cancelled", "Upload cancelled."));
    opts.signal?.addEventListener("abort", () => xhr.abort());
    xhr.send(form);
  });
}

type UploadOpts = {
  orgId: string;
  token: string;
  file: Blob;
  fileName: string;
  kind: "image" | "video" | "thumbnail";
  propertyId?: string;
  onProgress?: (fraction: number) => void;
  signal?: AbortSignal;
};

async function postJson(url: string, token: string, body: unknown, signal?: AbortSignal) {
  const res = await fetch(url, {
    method: "POST",
    headers: { Authorization: `Bearer ${token}`, "Content-Type": "application/json" },
    body: JSON.stringify(body),
    signal,
  }).catch((e) => {
    if (signal?.aborted) throw new ApiError(499, "Cancelled", "Upload cancelled.");
    throw e;
  });
  const data = (await res.json().catch(() => ({}))) as Record<string, unknown>;
  if (!res.ok) {
    throw new ApiError(
      res.status,
      String(data.title || "Upload failed"),
      String(data.detail || data.message || "Upload failed. Try again."),
    );
  }
  return data;
}

/** PUT with upload progress (fetch has none). */
function putWithProgress(url: string, file: Blob, contentType: string, opts: UploadOpts): Promise<void> {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open("PUT", url);
    xhr.setRequestHeader("Content-Type", contentType);
    xhr.timeout = 30 * 60 * 1000;
    xhr.upload.onprogress = (e) => {
      if (e.lengthComputable) opts.onProgress?.(e.loaded / e.total);
    };
    xhr.onload = () => {
      if (xhr.status >= 200 && xhr.status < 300) return resolve();
      const body = xhr.responseText.toLowerCase();
      const detail =
        xhr.status === 413 || body.includes("maximum allowed size")
          ? "This file is larger than storage allows. Compress it and try again."
          : body.includes("mime")
            ? "Storage doesn't accept this file type yet. Export it as MP4 and try again."
            : "Upload to storage failed. Try again.";
      reject(new ApiError(xhr.status, "Upload failed", detail));
    };
    xhr.onerror = () => reject(new ApiError(0, "Network error", "Upload failed — check your connection."));
    xhr.ontimeout = () => reject(new ApiError(408, "Timeout", "Upload timed out. Try a smaller file."));
    xhr.onabort = () => reject(new ApiError(499, "Cancelled", "Upload cancelled."));
    opts.signal?.addEventListener("abort", () => xhr.abort());
    xhr.send(file);
  });
}

/**
 * Videos go straight from the browser to Supabase Storage (one-time signed link), so they skip
 * the Next proxy (10–16 MB body limit) and the API server. Falls back to the regular upload when
 * the server has no Storage (local development) or for photos.
 */
export async function uploadCreativeMediaDirect(opts: UploadOpts): Promise<UploadedMedia> {
  if (opts.kind !== "video") return uploadCreativeMedia(opts);
  const base = `${apiBase()}/api/v1/orgs/${opts.orgId}/creative-media/direct-uploads`;
  const contentType = typeOf({ type: opts.file.type, name: opts.fileName }) || "video/mp4";
  let start: Record<string, unknown>;
  try {
    start = await postJson(
      base,
      opts.token,
      {
        kind: opts.kind,
        fileName: opts.fileName,
        contentType,
        sizeBytes: opts.file.size,
        propertyId: opts.propertyId || undefined,
      },
      opts.signal,
    );
  } catch (e) {
    if (e instanceof ApiError && e.status === 409) return uploadCreativeMedia(opts);
    throw e;
  }
  await putWithProgress(String(start.uploadUrl), opts.file, String(start.contentType || contentType), opts);
  const done = await postJson(`${base}/complete`, opts.token, { ticket: start.ticket }, opts.signal);
  return { ...(done as UploadedMedia), url: resolveMediaUrl(String(done.url || "")) };
}
