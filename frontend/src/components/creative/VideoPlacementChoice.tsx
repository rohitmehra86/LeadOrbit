"use client";

import clsx from "clsx";
import { Clapperboard, LayoutGrid } from "lucide-react";
import type { CreativeMedia, PlacementMode } from "@/lib/creativeMedia";
import { REELS_CONTENT_RULES, blockingReelsIssues, reelsIssues } from "@/lib/metaReels";

type Props = {
  value: PlacementMode;
  onChange: (m: PlacementMode) => void;
  media: Pick<CreativeMedia, "kind" | "width" | "height" | "durationSec">;
  /** Ad text, checked against Meta's Reels caption length. */
  primaryText: string;
  /** Instagram account linked in Connect Meta (else Reels run on Facebook only). */
  instagram?: string | null;
  disabled?: boolean;
};

const OPTIONS: { id: PlacementMode; title: string; body: string; Icon: typeof LayoutGrid }[] = [
  {
    id: "all",
    title: "Everywhere",
    body: "Feeds, Stories and Reels. Meta shows it where leads are cheapest.",
    Icon: LayoutGrid,
  },
  {
    id: "reels",
    title: "Reels only",
    body: "Full-screen between reels, on phones. Needs a 9:16 vertical video.",
    Icon: Clapperboard,
  },
];

/** Video ads only: run everywhere, or as a Reel on Facebook and Instagram (Meta's Reels rules). */
export function VideoPlacementChoice({ value, onChange, media, primaryText, instagram, disabled }: Props) {
  const where = instagram ? "Facebook and Instagram" : "Facebook";
  const issues = reelsIssues(media, "reels", primaryText);
  const blocks = blockingReelsIssues(issues);
  const fits = blocks.length === 0 && Boolean(media.width && media.height);

  return (
    <fieldset className="space-y-3">
      <legend className="label">Where should your video run?</legend>
      <div className="grid gap-3 sm:grid-cols-2" role="radiogroup" aria-label="Video placement">
        {OPTIONS.map(({ id, title, body, Icon }) => {
          const on = value === id;
          // Can't pick Reels for a file that breaks Meta's Reels rules (can always switch away).
          const locked = id === "reels" && blocks.length > 0 && !on;
          return (
            <button
              key={id}
              type="button"
              role="radio"
              aria-checked={on}
              disabled={disabled || locked}
              title={locked ? blocks[0].text : undefined}
              onClick={() => onChange(id)}
              className={clsx(
                "flex gap-3 rounded-2xl border-2 p-4 text-left transition disabled:cursor-not-allowed disabled:opacity-60",
                on ? "border-signal-dim bg-signal/10" : "border-ink/10 bg-white hover:border-signal/50",
              )}
            >
              <Icon className="mt-0.5 h-5 w-5 shrink-0 text-signal-dim" aria-hidden />
              <span className="min-w-0">
                <span className="flex flex-wrap items-center gap-x-2 gap-y-1 font-semibold">
                  {title}
                  {id === "reels" && fits ? (
                    <span className="whitespace-nowrap rounded-full bg-signal-dim px-2 py-0.5 text-[10px] font-bold uppercase text-white">
                      Fits Reels
                    </span>
                  ) : null}
                </span>
                <span className="mt-0.5 block text-sm text-ink-mute">{body}</span>
              </span>
            </button>
          );
        })}
      </div>

      {value === "reels" ? (
        <>
          <p className="text-sm text-ink-mute">
            Runs as a Reel on {where}.
            {instagram ? "" : " Link Instagram in Meta Integrations to add Instagram Reels."}
          </p>
          {blocks.length ? (
            <p className="text-sm font-semibold text-ink">
              Fix this to publish: upload a video that meets Meta&apos;s rules, or choose Everywhere.
            </p>
          ) : null}
          {issues.length ? (
            <ul className="space-y-1 text-sm" aria-label="Meta Reels checks">
              {issues.map((i) => (
                <li
                  key={i.text}
                  role={i.level === "block" ? "alert" : undefined}
                  className={clsx(
                    "rounded-xl px-3 py-2",
                    i.level === "block" ? "bg-danger/10 font-semibold text-danger" : "bg-amber-50 text-amber-900",
                  )}
                >
                  {i.text}
                </li>
              ))}
            </ul>
          ) : null}
          <div className="rounded-xl bg-mist/60 p-3 text-sm text-ink-mute">
            <p className="font-semibold text-ink">Meta&apos;s Reels rules</p>
            <ul className="mt-1 space-y-0.5">
              <li>• Keep text and logos out of the top 14%, bottom 35% and side 6% (turn on the safe zone in the preview).</li>
              {REELS_CONTENT_RULES.map((r) => (
                <li key={r}>• {r}</li>
              ))}
            </ul>
          </div>
        </>
      ) : (
        <p className="text-sm text-ink-mute">
          Runs on {where}, including Reels.
          {blocks.length ? ` Reels only isn't available: ${blocks[0].text}` : ""}
        </p>
      )}
    </fieldset>
  );
}
