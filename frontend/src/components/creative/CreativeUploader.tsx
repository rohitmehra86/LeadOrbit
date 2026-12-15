"use client";

import { useRef, useState } from "react";
import clsx from "clsx";
import { ApiError } from "@/lib/api";
import {
  ACCEPT,
  type CreativeMedia,
  type MediaKind,
  type Placement,
  type PlacementMode,
  VIDEO_MAX_BYTES,
  formatBytes,
  formatDuration,
  mediaWarnings,
  probeImage,
  probeVideo,
  uploadCreativeMedia,
  uploadCreativeMediaDirect,
  validateFileBasic,
  validateProbed,
} from "@/lib/creativeMedia";
import { reelsIssues } from "@/lib/metaReels";

type Props = {
  orgId: string;
  token: string | null;
  propertyId?: string;
  kind: MediaKind;
  media: CreativeMedia | null;
  /** Signed preview URL for the current media (thumbnail for the file card). */
  mediaUrl?: string;
  posterUrl?: string;
  placement: Placement;
  placementMode?: PlacementMode;
  onKindChange: (k: MediaKind) => void;
  onUploaded: (m: CreativeMedia, url: string, posterUrl?: string) => void;
  onRemove: () => void;
  /** Progress label for the preview overlay, or null when idle. */
  onBusyChange?: (label: string | null) => void;
};

const TIPS: Record<MediaKind, string[]> = {
  image: [
    "Recommended at least 1080 px wide, JPG or PNG, up to 15 MB.",
    "For Reels and Stories use 9:16 (1080×1920). Keep text out of the top 14% and bottom 35%.",
    "Use a real photo of the project, or the layout map for plots.",
    "Keep text on the image short. Put the details in the copy.",
  ],
  video: [
    `MP4 or MOV (iPhone) up to ${formatBytes(VIDEO_MAX_BYTES)}. 15–60 seconds works best.`,
    "Reels: 9:16 vertical, 1080×1920 or Meta's recommended 1440×2560, up to 15 minutes.",
    "Use original or royalty-free audio — Meta doesn't allow licensed music in Reels ads.",
    "Show the site in the first 3 seconds — most people watch muted.",
  ],
};

export function CreativeUploader({
  orgId,
  token,
  propertyId,
  kind,
  media,
  mediaUrl,
  posterUrl,
  placement,
  placementMode = "all",
  onKindChange,
  onUploaded,
  onRemove,
  onBusyChange,
}: Props) {
  const inputRef = useRef<HTMLInputElement>(null);
  const abortRef = useRef<AbortController | null>(null);
  const [dragging, setDragging] = useState(false);
  const [progress, setProgress] = useState<number | null>(null);
  const [stage, setStage] = useState("");
  const [error, setError] = useState("");
  const [note, setNote] = useState("");
  const busy = progress !== null;

  function setBusy(label: string | null, p: number | null) {
    setStage(label || "");
    setProgress(p);
    onBusyChange?.(label);
  }

  async function handleFile(file: File) {
    if (!token || busy) return;
    setError("");
    setNote("");
    const basic = validateFileBasic(file, kind);
    if (basic) {
      setError(basic);
      return;
    }
    const controller = new AbortController();
    abortRef.current = controller;
    try {
      setBusy("Checking file…", 0);
      let width = 0;
      let height = 0;
      let durationSec: number | undefined;
      let thumbnail: Blob | null = null;
      if (kind === "image") {
        ({ width, height } = await probeImage(file));
      } else {
        const v = await probeVideo(file);
        ({ width, height, thumbnail } = v);
        durationSec = v.durationSec || undefined;
        if (!v.playable) {
          setNote("This browser can't play this video format, so there's no preview. Meta can still use it.");
        }
      }
      const invalid = width && height ? validateProbed(kind, { width, height, durationSec }) : null;
      if (invalid) {
        setError(invalid);
        setBusy(null, null);
        return;
      }

      const up = await uploadCreativeMediaDirect({
        orgId,
        token,
        file,
        fileName: file.name,
        kind,
        propertyId,
        signal: controller.signal,
        onProgress: (f) => {
          const pct = Math.round(f * 100);
          setBusy(`Uploading ${pct}%`, f);
        },
      });

      let thumbnailId: string | undefined;
      let thumbUrl: string | undefined;
      if (kind === "video" && thumbnail) {
        setBusy("Saving cover frame…", 1);
        try {
          const t = await uploadCreativeMedia({
            orgId,
            token,
            file: thumbnail,
            fileName: "cover.jpg",
            kind: "thumbnail",
            propertyId,
            signal: controller.signal,
          });
          thumbnailId = t.id;
          thumbUrl = t.url;
        } catch {
          // Non-fatal: launch falls back to Meta's own generated thumbnail.
        }
      }

      onUploaded(
        {
          kind,
          mediaId: up.id,
          contentType: up.contentType,
          fileName: up.fileName || file.name,
          sizeBytes: up.sizeBytes || file.size,
          width: width || undefined,
          height: height || undefined,
          durationSec,
          thumbnailId,
        },
        up.url,
        thumbUrl,
      );
    } catch (err) {
      if (!(err instanceof ApiError && err.status === 499)) {
        setError(
          err instanceof ApiError ? err.message : err instanceof Error ? err.message : "Upload failed",
        );
      }
    } finally {
      abortRef.current = null;
      setBusy(null, null);
      if (inputRef.current) inputRef.current.value = "";
    }
  }

  // Reels-only videos get Meta's Reels checks in the placement chooser; everything else gets
  // them here as advice (the ad still runs in feeds if it misses a Reels rule).
  const warnings = media
    ? [
        ...mediaWarnings(media, placement),
        ...(placementMode === "reels" && media.kind === "video" ? [] : reelsIssues(media, "all").map((i) => i.text)),
      ]
    : [];
  const noun = kind === "image" ? "photo" : "video";

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap gap-2" role="radiogroup" aria-label="Creative type">
        {(["image", "video"] as const).map((k) => {
          const locked = !!media && media.kind !== k;
          return (
            <button
              key={k}
              type="button"
              role="radio"
              aria-checked={kind === k}
              disabled={busy || locked}
              title={locked ? `Remove the current ${media?.kind === "image" ? "photo" : "video"} to switch` : undefined}
              onClick={() => {
                setError("");
                onKindChange(k);
              }}
              className={clsx(
                "h-[42px] rounded-full border px-5 text-sm font-semibold transition disabled:cursor-not-allowed",
                kind === k
                  ? "border-signal-dim bg-signal-dim text-white"
                  : "border-ink/20 bg-white text-ink hover:border-signal/50 disabled:opacity-50",
              )}
            >
              {k === "image" ? "Image" : "Video"}
            </button>
          );
        })}
      </div>

      <input
        ref={inputRef}
        type="file"
        className="sr-only"
        accept={ACCEPT[kind]}
        aria-label={`Choose a ${noun}`}
        onChange={(e) => {
          const f = e.target.files?.[0];
          if (f) void handleFile(f);
        }}
      />

      {media ? (
        <div className="flex flex-wrap items-center gap-4 rounded-2xl border border-ink/15 bg-white p-4">
          <div className="relative h-20 w-20 shrink-0 overflow-hidden rounded-xl bg-mist">
            {media.kind === "image" && mediaUrl ? (
              // eslint-disable-next-line @next/next/no-img-element -- signed, short-lived storage URL
              <img src={mediaUrl} alt="" className="h-full w-full object-cover" />
            ) : media.kind === "video" && posterUrl ? (
              // eslint-disable-next-line @next/next/no-img-element -- signed, short-lived storage URL
              <img src={posterUrl} alt="" className="h-full w-full object-cover" />
            ) : (
              <span className="flex h-full items-center justify-center text-xs font-bold text-ink-mute">
                {media.kind === "video" ? "VIDEO" : "IMAGE"}
              </span>
            )}
          </div>
          <div className="min-w-0 flex-1">
            <p className="truncate font-semibold">{media.fileName}</p>
            <p className="text-xs text-ink-mute">
              {[
                formatBytes(media.sizeBytes),
                media.width && media.height ? `${media.width}×${media.height}` : "",
                media.durationSec ? formatDuration(media.durationSec) : "",
              ]
                .filter(Boolean)
                .join(" · ")}
            </p>
            <p className="mt-1 text-xs font-semibold text-signal-dim">✓ Attached to this campaign</p>
          </div>
          <div className="flex gap-2">
            <button
              type="button"
              className="btn-ghost px-3 py-1.5 text-sm"
              disabled={busy}
              onClick={() => inputRef.current?.click()}
            >
              Replace
            </button>
            <button
              type="button"
              className="btn-ghost px-3 py-1.5 text-sm text-danger"
              disabled={busy}
              onClick={() => {
                setNote("");
                onRemove();
              }}
            >
              Remove
            </button>
          </div>
        </div>
      ) : (
        <div
          onDragOver={(e) => {
            e.preventDefault();
            if (!busy) setDragging(true);
          }}
          onDragLeave={() => setDragging(false)}
          onDrop={(e) => {
            e.preventDefault();
            setDragging(false);
            const f = e.dataTransfer.files?.[0];
            if (f) void handleFile(f);
          }}
          className={clsx(
            "flex flex-wrap items-center justify-between gap-4 rounded-2xl border-2 border-dashed p-5 transition md:p-6",
            dragging ? "border-signal bg-signal/10" : "border-signal-dim/40 bg-mist/40",
          )}
        >
          <div className="min-w-0">
            <p className="text-lg font-semibold">
              {kind === "image" ? "Drop one project photo or floor plan" : "Drop one project video"}
            </p>
            <p className="text-sm text-ink-mute">
              {kind === "image"
                ? "JPG or PNG. A real site photo works best."
                : `MP4 or MOV, up to ${formatBytes(VIDEO_MAX_BYTES)}. Vertical reels work best.`}
            </p>
            <p className="mt-1 text-sm font-semibold text-signal-dim">
              {busy ? stage : "No file attached yet"}
            </p>
          </div>
          {busy ? (
            <button type="button" className="btn-ghost" onClick={() => abortRef.current?.abort()}>
              Cancel
            </button>
          ) : (
            <button type="button" className="btn-ghost" disabled={!token} onClick={() => inputRef.current?.click()}>
              Upload {kind === "image" ? "image" : "video"}
            </button>
          )}
          {busy && progress !== null ? (
            <div className="h-1.5 w-full overflow-hidden rounded-full bg-ink/10" aria-hidden>
              <div className="h-full bg-signal-dim transition-all" style={{ width: `${Math.round(progress * 100)}%` }} />
            </div>
          ) : null}
        </div>
      )}

      {error ? (
        <p role="alert" className="rounded-xl bg-danger/10 px-3 py-2 text-sm font-semibold text-danger">
          {error}
        </p>
      ) : null}
      {note ? <p className="text-sm text-ink-mute">{note}</p> : null}
      {warnings.length ? (
        <ul className="space-y-1 rounded-xl border border-amber-300 bg-amber-50 p-3 text-sm text-amber-900">
          {warnings.map((w) => (
            <li key={w}>• {w}</li>
          ))}
        </ul>
      ) : null}

      <ul className="space-y-1 text-sm text-ink-mute">
        {TIPS[kind].map((t) => (
          <li key={t}>• {t}</li>
        ))}
      </ul>
    </div>
  );
}
