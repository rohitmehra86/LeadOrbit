/**
 * "Upload project video": turns any phone video into a Meta-ready Reel in the browser.
 *
 * - 1080×1920 (9:16) H.264 MP4 at 30 fps, sized to stay under our 50 MB upload limit.
 * - Vertical videos that are not 9:16 (for example 4:5) are shown whole, with no blurred bars.
 * - Sideways or square videos are shown whole over a soft blurred copy (see drawReelFrame).
 * - The user picks a start and a length (Meta recommends 15–60 seconds), and can drop the
 *   original sound (licensed music isn't allowed in Reels ads).
 * - The caller's `draw` function paints each frame. Video export does not add the image text layover.
 *
 * Uses Mediabunny (WebCodecs). It is loaded only when needed, so pages that never make a Reel
 * don't download it.
 */
import type { ReelSource } from "@/lib/adImage";

export const REEL_WIDTH = 1080;
export const REEL_HEIGHT = 1920;
export const REEL_FPS = 30;
export const REEL_MIN_SEC = 5;
export const REEL_MAX_SEC = 60;
export const REEL_DEFAULT_SEC = 30;
/** Length choices offered to the user. */
export const REEL_LENGTHS = [15, 30, 45, 60] as const;
/** Our upload limit is 50 MB; aim lower so the MP4 container and bitrate swings fit. */
export const REEL_TARGET_BYTES = 44 * 1024 * 1024;
/** Biggest phone video we try to open (the result is always small). */
export const REEL_RAW_MAX_BYTES = 4 * 1024 * 1024 * 1024;
const AUDIO_BPS = 128_000;
const VIDEO_MAX_BPS = 8_000_000;
const VIDEO_MIN_BPS = 1_500_000;

export const VIDEO_EXTENSIONS = ["mp4", "mov", "m4v", "webm", "mkv", "3gp"];

/** True for files we will try to open as a video. */
export function looksLikeVideo(file: Pick<File, "type" | "name">): boolean {
  if ((file.type || "").toLowerCase().startsWith("video/")) return true;
  return VIDEO_EXTENSIONS.includes(file.name.toLowerCase().split(".").pop() || "");
}

/**
 * The part of the video that becomes the Reel. Keeps at least {@link REEL_MIN_SEC} seconds
 * (or the whole clip if it is shorter) and at most {@link REEL_MAX_SEC}.
 */
export function planTrim(durationSec: number, startSec: number, lengthSec: number): { start: number; end: number; length: number } {
  const dur = Math.max(0, durationSec || 0);
  const length = Math.min(dur, Math.max(Math.min(REEL_MIN_SEC, dur), Math.min(REEL_MAX_SEC, lengthSec || REEL_DEFAULT_SEC)));
  const start = Math.min(Math.max(0, startSec || 0), Math.max(0, dur - length));
  const r = (n: number) => Math.round(n * 100) / 100;
  return { start: r(start), end: r(start + length), length: r(length) };
}

/** Video bitrate that keeps a Reel of this length under {@link REEL_TARGET_BYTES}. */
export function reelVideoBitrate(lengthSec: number, withSound: boolean): number {
  const budget = (REEL_TARGET_BYTES * 8) / Math.max(1, lengthSec);
  const video = (budget - (withSound ? AUDIO_BPS : 0)) * 0.9;
  return Math.round(Math.min(VIDEO_MAX_BPS, Math.max(VIDEO_MIN_BPS, video)));
}

/** Plain-language reason a video can't be turned into a Reel. */
export function reelProblemText(reason: string): string {
  switch (reason) {
    case "too_big":
      return "This video is bigger than 4 GB. Trim it on your phone first, or send it to yourself on WhatsApp and use that copy.";
    case "not_video":
      return "This file isn't a video. Upload the MP4 or MOV from your phone or camera.";
    case "undecodable_source_codec":
    case "unknown_source_codec":
      return "Your browser can't open this video format (often iPhone HEVC videos on Windows). Send the video to yourself on WhatsApp and upload that copy, or on iPhone set Settings → Camera → Formats → Most Compatible.";
    case "no_encodable_target_codec":
    case "no_encoder":
      return "This browser can't make videos. Open LeadOrbit in Chrome or Edge on a computer, or choose Option 2 to upload a finished video.";
    case "no_video":
      return "This file has no picture, only sound. Upload a video of the project.";
    default:
      return "We couldn't make the Reel from this video. Try another video, or open LeadOrbit in Chrome or Edge.";
  }
}

export class ReelError extends Error {
  constructor(public reason: string) {
    super(reelProblemText(reason));
  }
}

export type ReelSourceInfo = { durationSec: number; width: number; height: number; hasSound: boolean };

/** Reads a video's length, size and whether it has sound; throws a ReelError when it can't be used. */
export async function probeReelSource(file: File): Promise<ReelSourceInfo> {
  if (file.size > REEL_RAW_MAX_BYTES) throw new ReelError("too_big");
  if (!looksLikeVideo(file)) throw new ReelError("not_video");
  const mb = await import("mediabunny");
  const input = new mb.Input({ source: new mb.BlobSource(file), formats: mb.ALL_FORMATS });
  try {
    const video = await input.getPrimaryVideoTrack().catch(() => null);
    if (!video) throw new ReelError("no_video");
    if (!(await video.canDecode())) throw new ReelError("undecodable_source_codec");
    const audio = await input.getPrimaryAudioTrack().catch(() => null);
    const durationSec = await input.computeDuration();
    return { durationSec, width: video.displayWidth, height: video.displayHeight, hasSound: Boolean(audio) };
  } catch (e) {
    if (e instanceof ReelError) throw e;
    throw new ReelError("not_video");
  } finally {
    input.dispose?.();
  }
}

/** True when this browser can encode H.264 at 1080×1920. */
export async function canMakeReels(): Promise<boolean> {
  if (typeof window === "undefined" || typeof VideoEncoder === "undefined") return false;
  try {
    const mb = await import("mediabunny");
    return await mb.canEncodeVideo("avc", { width: REEL_WIDTH, height: REEL_HEIGHT });
  } catch {
    return false;
  }
}

export type MakeReelOptions = {
  start: number;
  end: number;
  /** Drop the original sound (music rights). */
  mute: boolean;
  /** Draws one frame; `frame` is null when there is none. `tSec` is from the start of the Reel. */
  draw: (ctx: CanvasRenderingContext2D, frame: ReelSource | null, tSec: number, totalSec: number) => void;
  onProgress?: (fraction: number) => void;
  signal?: AbortSignal;
  fileName?: string;
};

export type MadeReel = {
  file: File;
  /** The branded frame at about 1 second, for Meta's video cover. */
  cover: Blob | null;
  durationSec: number;
  /** Things we changed that the user should know about. */
  notes: string[];
};

function newCanvas(w: number, h: number): HTMLCanvasElement {
  const c = document.createElement("canvas");
  c.width = w;
  c.height = h;
  return c;
}

/** Converts the chosen part of `file` into a branded 1080×1920 MP4. */
export async function makeReel(file: File, o: MakeReelOptions): Promise<MadeReel> {
  if (!(await canMakeReels())) throw new ReelError("no_encoder");
  const mb = await import("mediabunny");
  const input = new mb.Input({ source: new mb.BlobSource(file), formats: mb.ALL_FORMATS });
  const target = new mb.BufferTarget();
  const output = new mb.Output({ format: new mb.Mp4OutputFormat({ fastStart: "in-memory" }), target });
  const total = Math.max(0.1, o.end - o.start);
  const out = newCanvas(REEL_WIDTH, REEL_HEIGHT);
  const ctx = out.getContext("2d");
  if (!ctx) throw new ReelError("no_encoder");
  // Each decoded frame is copied upright onto this canvas first (handles phone rotation).
  let frameCanvas: HTMLCanvasElement | null = null;
  let firstTs: number | null = null;
  let cover: Blob | null = null;
  let coverTaken = false;
  const notes: string[] = [];

  const conversion = await mb.Conversion.init({
    input,
    output,
    tracks: "primary",
    trim: { start: o.start, end: o.end },
    showWarnings: false,
    video: {
      codec: "avc",
      frameRate: REEL_FPS,
      forceTranscode: true,
      quality: new mb.Quality({ bitrate: reelVideoBitrate(total, !o.mute), bitrateMode: "variable" }),
      keyFrameInterval: 2,
      processedWidth: REEL_WIDTH,
      processedHeight: REEL_HEIGHT,
      process: (sample) => {
        const w = sample.displayWidth;
        const h = sample.displayHeight;
        if (!frameCanvas || frameCanvas.width !== w || frameCanvas.height !== h) frameCanvas = newCanvas(w, h);
        const fctx = frameCanvas.getContext("2d");
        fctx?.clearRect(0, 0, w, h);
        if (fctx) sample.drawWithFit(fctx, { fit: "fill" });
        if (firstTs === null) firstTs = sample.timestamp;
        const tSec = Math.max(0, sample.timestamp - firstTs);
        o.draw(ctx, { src: frameCanvas, width: w, height: h }, tSec, total);
        if (!coverTaken && tSec >= Math.min(1, total / 3)) {
          coverTaken = true;
          const c = newCanvas(REEL_WIDTH, REEL_HEIGHT);
          c.getContext("2d")?.drawImage(out, 0, 0);
          c.toBlob((b) => (cover = b), "image/jpeg", 0.88);
        }
        return out;
      },
    },
    audio: o.mute ? { discard: true } : { codec: "aac", quality: new mb.Quality({ bitrate: AUDIO_BPS }), numberOfChannels: 2, sampleRate: 48000 },
  });

  const videoDropped = conversion.discardedTracks.find((d) => d.track.isVideoTrack());
  if (videoDropped || !conversion.isValid) {
    await input.dispose?.();
    throw new ReelError(videoDropped?.reason || "unknown");
  }
  const audioDropped = conversion.discardedTracks.find((d) => d.track.isAudioTrack() && d.reason !== "discarded_by_user");
  if (audioDropped && !o.mute) notes.push("Your browser couldn't keep the sound, so the Reel is silent. Meta still runs it.");

  conversion.onProgress = (p) => o.onProgress?.(p);
  const abort = () => void conversion.cancel();
  o.signal?.addEventListener("abort", abort);
  try {
    await conversion.execute();
  } finally {
    o.signal?.removeEventListener("abort", abort);
    input.dispose?.();
  }
  if (o.signal?.aborted) throw new DOMException("Cancelled", "AbortError");
  const buffer = target.buffer;
  if (!buffer) throw new ReelError("unknown");
  // toBlob is async; give the cover a moment to finish.
  for (let i = 0; i < 20 && coverTaken && !cover; i++) await new Promise((r) => setTimeout(r, 50));
  const base = (o.fileName || file.name).replace(/\.[^.]+$/, "").replace(/[^a-zA-Z0-9-_]+/g, "-").slice(0, 40) || "reel";
  return {
    file: new File([buffer], `${base}-reel.mp4`, { type: "video/mp4" }),
    cover,
    durationSec: total,
    notes,
  };
}
