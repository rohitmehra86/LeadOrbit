"use client";

import { AlertTriangle, CheckCircle2, Lightbulb, ShieldAlert } from "lucide-react";
import type { RuleHit } from "@/lib/adRules";

const STYLE = {
  block: { box: "border-red-300 bg-red-50 text-red-950", icon: ShieldAlert, tag: "Must change" },
  warn: { box: "border-amber-300 bg-amber-50 text-amber-950", icon: AlertTriangle, tag: "Check this" },
  tip: { box: "border-slate-line bg-electric-mist text-ink", icon: Lightbulb, tag: "Tip" },
} as const;

/**
 * Ad rules check results in plain words: what was found, why it matters, what to write instead.
 * `onFix` gets the hit so the caller can jump to the field; omit it to hide the button.
 */
export function AdRulesPanel({
  hits,
  onFix,
  fixLabel = "Fix",
  compact = false,
  showPassed = true,
}: {
  hits: RuleHit[];
  onFix?: (hit: RuleHit) => void;
  fixLabel?: string;
  compact?: boolean;
  /** Show a green "passed" line when there are no hits. */
  showPassed?: boolean;
}) {
  if (!hits.length) {
    return showPassed ? (
      <div className="flex items-start gap-2 rounded-xl border border-emerald-200 bg-emerald-50 px-4 py-3 text-sm text-emerald-950">
        <CheckCircle2 size={18} className="mt-0.5 shrink-0" aria-hidden />
        <div>
          <p className="font-semibold">Ad rules check passed</p>
          {compact ? null : (
            <p className="mt-0.5">
              No promises of returns, no &ldquo;risk-free&rdquo; claims and no wording that excludes buyers. These
              are the most common reasons Meta rejects property ads.
            </p>
          )}
        </div>
      </div>
    ) : null;
  }
  const blocks = hits.filter((h) => h.level === "block").length;
  return (
    <section aria-label="Ad rules check" className="space-y-2">
      {compact ? null : (
        <p className="text-sm font-semibold text-ink">
          Ad rules check{" "}
          <span className="font-normal text-ink-mute">
            {blocks
              ? `· ${blocks} thing${blocks > 1 ? "s" : ""} must change before publishing`
              : "· nothing blocks publishing, but please check"}
          </span>
        </p>
      )}
      <ul className="space-y-2">
        {hits.map((h, i) => {
          const s = STYLE[h.level];
          const Icon = s.icon;
          return (
            <li key={`${h.rule}-${h.field}-${i}`} className={`flex items-start gap-2 rounded-xl border px-3 py-2.5 text-sm ${s.box}`}>
              <Icon size={18} className="mt-0.5 shrink-0" aria-hidden />
              <div className="min-w-0 flex-1">
                <p>
                  <span className="mr-1.5 rounded bg-white/70 px-1.5 py-0.5 text-xs font-bold uppercase tracking-wide">
                    {s.tag}
                  </span>
                  {h.match ? (
                    <>
                      {h.field ? <span className="font-semibold">{h.field}: </span> : null}
                      &ldquo;{h.match}&rdquo;
                    </>
                  ) : null}
                </p>
                <p className="mt-1">{h.why}</p>
                <p className="mt-0.5 opacity-80">{h.fix}</p>
              </div>
              {onFix ? (
                <button type="button" className="shrink-0 text-sm font-semibold underline" onClick={() => onFix(h)}>
                  {fixLabel}
                </button>
              ) : null}
            </li>
          );
        })}
      </ul>
    </section>
  );
}
