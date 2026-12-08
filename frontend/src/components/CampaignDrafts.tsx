"use client";

import Link from "next/link";
import clsx from "clsx";
import { WIZARD_STEPS } from "@/lib/campaignWizard";
import type { DraftSummary } from "@/lib/types";

export function timeAgo(iso: string): string {
  const then = new Date(iso).getTime();
  if (Number.isNaN(then)) return "";
  const s = Math.max(0, Math.round((Date.now() - then) / 1000));
  if (s < 60) return "just now";
  const m = Math.round(s / 60);
  if (m < 60) return `${m} min ago`;
  const h = Math.round(m / 60);
  if (h < 24) return `${h} hr ago`;
  const d = Math.round(h / 24);
  if (d < 30) return `${d} day${d === 1 ? "" : "s"} ago`;
  return new Date(iso).toLocaleDateString("en-IN", { day: "numeric", month: "short", year: "numeric" });
}

function stepLabel(step: number): string {
  const s = WIZARD_STEPS.find((x) => x.n === step);
  return s ? `Step ${s.n} of 5 · ${s.label}` : `Step ${step}`;
}

/**
 * Open campaign drafts with resume + delete. Pass `onOpen` to resume in place (wizard), or
 * `hrefFor` to navigate to the wizard (other pages).
 */
export function DraftList({
  drafts,
  activeId,
  busy,
  onOpen,
  hrefFor,
  onDelete,
  className,
}: {
  drafts: DraftSummary[];
  activeId?: string;
  busy?: boolean;
  onOpen?: (id: string) => void;
  hrefFor?: (id: string) => string;
  onDelete: (id: string) => void;
  className?: string;
}) {
  return (
    <div className={clsx("panel mb-6 overflow-hidden", className)}>
      <div className="border-b border-ink/10 px-4 py-3">
        <p className="label mb-0">Saved drafts</p>
      </div>
      {drafts.length === 0 ? (
        <p className="px-4 py-5 text-sm text-ink-mute">
          No saved drafts. Drafts save automatically as you move through the steps.
        </p>
      ) : (
        <ul className="divide-y divide-ink/5">
          {drafts.map((d) => {
            const active = d.id === activeId;
            return (
              <li key={d.id} className="flex flex-wrap items-center justify-between gap-3 px-4 py-3">
                <div className="min-w-0">
                  <p className="truncate font-semibold">
                    {d.title || "Untitled campaign"}
                    {active ? (
                      <span className="ml-2 rounded-full bg-signal-dim px-2 py-0.5 text-[11px] font-bold text-white">
                        Editing
                      </span>
                    ) : null}
                  </p>
                  <p className="text-xs text-ink-mute">
                    {stepLabel(d.step)} · edited {timeAgo(d.updatedAt)}
                  </p>
                </div>
                <div className="flex gap-2">
                  {active ? null : hrefFor ? (
                    <Link className="btn-ghost px-3 py-1.5 text-sm" href={hrefFor(d.id)}>
                      Resume
                    </Link>
                  ) : (
                    <button
                      type="button"
                      className="btn-ghost px-3 py-1.5 text-sm"
                      disabled={busy}
                      onClick={() => onOpen?.(d.id)}
                    >
                      Resume
                    </button>
                  )}
                  <button
                    type="button"
                    className="btn-ghost px-3 py-1.5 text-sm text-danger"
                    disabled={busy}
                    onClick={() => onDelete(d.id)}
                    aria-label={`Delete draft ${d.title || "Untitled campaign"}`}
                  >
                    Delete
                  </button>
                </div>
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}
