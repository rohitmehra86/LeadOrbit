"use client";

import clsx from "clsx";
import { useState } from "react";
import { PLACEMENTS, type MediaKind, type Placement } from "@/lib/creativeMedia";

export type PreviewMedia = { kind: MediaKind; url: string; posterUrl?: string } | null;

type Props = {
  pageName: string;
  primaryText: string;
  headline: string;
  callToAction: string;
  media: PreviewMedia;
  placement: Placement;
  /** Show Feed / Story switcher above the card. */
  onPlacementChange?: (p: Placement) => void;
  /** Small caption under the empty-media hint, e.g. "2 & 3 BHK Flats · Rajpura". */
  subtitle?: string;
  emptyTitle?: string;
  emptyHint?: string;
  /** Uploading / processing state over the media box. */
  busyLabel?: string;
  className?: string;
};

/** Mobile-sized mock of how the ad renders on Facebook / Instagram. */
export function AdPreview({
  pageName,
  primaryText,
  headline,
  callToAction,
  media,
  placement,
  onPlacementChange,
  subtitle,
  emptyTitle = "Upload a file",
  emptyHint = "Your photo or video shows here",
  busyLabel,
  className,
}: Props) {
  const story = placement === "story_9_16";
  const ratio = PLACEMENTS.find((p) => p.id === placement)?.ratio ?? 1;
  const initial = (pageName.trim()[0] || "L").toUpperCase();
  const [expanded, setExpanded] = useState(false);
  // Facebook cuts captions after a few lines; we do the same but let you read the rest.
  const longText = primaryText.split("\n").length > 4 || primaryText.length > 180;

  return (
    <div className={clsx("space-y-3", className)}>
      {onPlacementChange ? (
        <div>
          <p className="label">Preview as</p>
          <div className="flex flex-wrap gap-2" role="tablist" aria-label="Ad placement preview">
            {PLACEMENTS.map((p) => (
              <button
                key={p.id}
                type="button"
                role="tab"
                aria-selected={placement === p.id}
                onClick={() => onPlacementChange(p.id)}
                className={clsx(
                  "h-[38px] rounded-full border px-4 text-sm font-semibold transition",
                  placement === p.id
                    ? "border-signal-dim bg-signal-dim text-white"
                    : "border-ink/20 bg-white text-ink hover:border-signal/50",
                )}
              >
                {p.label}
              </button>
            ))}
          </div>
        </div>
      ) : null}

      <div
        className={clsx(
          "mx-auto w-full overflow-hidden rounded-2xl border border-ink/10 bg-white shadow-sm",
          story ? "max-w-[300px]" : "max-w-[400px]",
        )}
        aria-label="Ad preview"
      >
        {story ? (
          <div className="relative bg-ink" style={{ aspectRatio: String(ratio) }}>
            <MediaBox
              media={media}
              emptyTitle={emptyTitle}
              emptyHint={emptyHint}
              subtitle={subtitle}
              busyLabel={busyLabel}
              dark
            />
            <div className="pointer-events-none absolute inset-x-0 top-0 flex items-center gap-2 bg-gradient-to-b from-black/60 to-transparent p-3 text-white">
              <Avatar initial={initial} />
              <div className="min-w-0 leading-tight">
                <p className="truncate text-sm font-semibold">{pageName}</p>
                <p className="text-[11px] opacity-80">Sponsored</p>
              </div>
            </div>
            <div className="pointer-events-none absolute inset-x-0 bottom-0 space-y-3 bg-gradient-to-t from-black/75 via-black/40 to-transparent p-4 pt-10 text-white">
              <p className="line-clamp-3 text-sm leading-snug">{primaryText}</p>
              <div className="rounded-full bg-white py-2 text-center text-sm font-bold text-ink">
                {callToAction}
              </div>
            </div>
          </div>
        ) : (
          <>
            <div className="flex items-center gap-2 px-3 pt-3">
              <Avatar initial={initial} />
              <div className="min-w-0 leading-tight">
                <p className="truncate text-sm font-semibold">{pageName}</p>
                <p className="text-[11px] text-ink-mute">Sponsored</p>
              </div>
            </div>
            <div className="px-3 py-2.5">
              <p className={clsx("whitespace-pre-line text-sm leading-snug", !expanded && "line-clamp-4")}>
                {primaryText}
              </p>
              {longText ? (
                <button
                  type="button"
                  className="mt-1 text-sm font-semibold text-ink-mute hover:text-ink"
                  onClick={() => setExpanded((v) => !v)}
                  aria-expanded={expanded}
                >
                  {expanded ? "See less" : "See more"}
                </button>
              ) : null}
            </div>
            <div className="relative border-y border-ink/10 bg-mist/60" style={{ aspectRatio: String(ratio) }}>
              <MediaBox
                media={media}
                emptyTitle={emptyTitle}
                emptyHint={emptyHint}
                subtitle={subtitle}
                busyLabel={busyLabel}
              />
            </div>
            <div className="flex items-center justify-between gap-3 bg-mist/40 px-3 py-2.5">
              <div className="min-w-0">
                <p className="text-[11px] uppercase tracking-wide text-ink-mute">Instant enquiry</p>
                <p className="line-clamp-2 text-sm font-semibold leading-snug">{headline}</p>
              </div>
              <span className="shrink-0 rounded-md bg-ink/10 px-3 py-2 text-xs font-bold">
                {callToAction}
              </span>
            </div>
          </>
        )}
      </div>
    </div>
  );
}

function Avatar({ initial }: { initial: string }) {
  return (
    <span className="inline-flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-signal-dim text-sm font-bold text-white">
      {initial}
    </span>
  );
}

function MediaBox({
  media,
  emptyTitle,
  emptyHint,
  subtitle,
  busyLabel,
  dark,
}: {
  media: PreviewMedia;
  emptyTitle: string;
  emptyHint: string;
  subtitle?: string;
  busyLabel?: string;
  dark?: boolean;
}) {
  return (
    <>
      {media?.url ? (
        media.kind === "video" ? (
          <video
            key={media.url}
            className="absolute inset-0 h-full w-full object-cover"
            src={media.url}
            poster={media.posterUrl}
            muted
            loop
            autoPlay
            playsInline
            controls={false}
            aria-label="Uploaded ad video"
          />
        ) : (
          // eslint-disable-next-line @next/next/no-img-element -- signed, short-lived storage URL
          <img
            key={media.url}
            className="absolute inset-0 h-full w-full object-cover"
            src={media.url}
            alt="Uploaded ad creative"
          />
        )
      ) : (
        <div
          className={clsx(
            "absolute inset-0 flex flex-col p-4",
            dark ? "items-center justify-center pb-24 text-center text-white/80" : "justify-end text-ink-mute",
          )}
        >
          <p className="text-[11px] font-bold uppercase tracking-wide">No file yet</p>
          <p className={clsx("font-display text-xl font-bold leading-tight", dark ? "text-white" : "text-ink/70")}>
            {emptyTitle}
          </p>
          <p className="mt-1 text-xs">{subtitle || emptyHint}</p>
        </div>
      )}
      {busyLabel ? (
        <div className="absolute inset-0 flex items-center justify-center bg-white/70 text-sm font-semibold text-ink">
          {busyLabel}
        </div>
      ) : null}
    </>
  );
}
