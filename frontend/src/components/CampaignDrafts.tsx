"use client";

import { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { resolveMediaUrl } from "@/lib/creativeMedia";
import { WIZARD_STEPS } from "@/lib/campaignWizard";
import type { DraftSummary } from "@/lib/types";
import { visibleDrafts } from "@/lib/drafts";
import { ConfirmDialog, ErrorBanner } from "@/components/ui";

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

const TOTAL_STEPS = 5;

function stepLabel(step: number): string {
  const s = WIZARD_STEPS.find((x) => x.n === step);
  return s ? `Step ${s.n} of ${TOTAL_STEPS} · ${s.label}` : `Step ${step}`;
}

function DraftThumb({ d }: { d: DraftSummary }) {
  const [broken, setBroken] = useState(false);
  const url = d.thumbnailUrl && !broken ? resolveMediaUrl(d.thumbnailUrl) : "";
  return (
    <div className="relative aspect-square w-20 shrink-0 overflow-hidden rounded-xl bg-mist sm:w-24">
      {url ? (
        // eslint-disable-next-line @next/next/no-img-element -- signed, short-lived storage URL
        <img src={url} alt="" loading="lazy" className="h-full w-full object-cover" onError={() => setBroken(true)} />
      ) : (
        <span className="flex h-full items-center justify-center px-1 text-center text-[11px] font-bold text-ink-mute">
          {d.mediaKind === "video" ? "VIDEO" : d.mediaKind === "image" ? "PHOTO" : "No creative yet"}
        </span>
      )}
      {d.mediaKind === "video" && url ? (
        <span className="absolute bottom-1 left-1 rounded bg-ink/75 px-1.5 py-0.5 text-[10px] font-bold text-white">
          ▶ Video
        </span>
      ) : null}
    </div>
  );
}

function DraftCard({
  d,
  href,
  busy,
  onDelete,
}: {
  d: DraftSummary;
  href: string;
  busy: boolean;
  onDelete: () => void;
}) {
  const step = Math.min(TOTAL_STEPS, Math.max(1, d.step || 1));
  const title = d.title || "Untitled campaign";
  return (
    <li className="panel flex gap-3 p-3 sm:gap-4 sm:p-4">
      <Link href={href} className="shrink-0" tabIndex={-1} aria-hidden>
        <DraftThumb d={d} />
      </Link>
      <div className="flex min-w-0 flex-1 flex-col justify-between gap-2">
        <div className="min-w-0">
          <Link href={href} className="block truncate font-semibold hover:text-signal-dim">
            {title}
          </Link>
          {d.subtitle && d.subtitle !== title ? (
            <p className="truncate text-sm text-ink-mute">{d.subtitle}</p>
          ) : null}
        </div>
        <div>
          <div
            className="h-1.5 w-full overflow-hidden rounded-full bg-ink/10"
            role="progressbar"
            aria-label="Draft progress"
            aria-valuemin={0}
            aria-valuemax={TOTAL_STEPS}
            aria-valuenow={step}
          >
            <div className="h-full bg-signal-dim" style={{ width: `${(step / TOTAL_STEPS) * 100}%` }} />
          </div>
          <p className="mt-1 text-xs text-ink-mute">
            {stepLabel(step)} · edited {timeAgo(d.updatedAt)}
          </p>
        </div>
        <div className="flex gap-2">
          <Link className="btn-signal px-4 py-1.5 text-sm" href={href}>
            Resume
          </Link>
          <button
            type="button"
            className="btn-ghost px-3 py-1.5 text-sm text-danger"
            disabled={busy}
            onClick={onDelete}
            aria-label={`Delete draft ${title}`}
          >
            Delete
          </button>
        </div>
      </div>
    </li>
  );
}

/**
 * Landing page of the Campaign Wizard: open drafts plus "New campaign". With no drafts it goes
 * straight to a blank wizard so first-time users never see an empty list.
 */
export function DraftsHome({ orgId, token }: { orgId: string; token: string | null }) {
  const router = useRouter();
  const pathname = usePathname();
  const [drafts, setDrafts] = useState<DraftSummary[] | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [pendingDeleteId, setPendingDeleteId] = useState("");
  const newHref = `${pathname}?new=1`;

  const load = useCallback(async () => {
    if (!token) return;
    try {
      const r = await api<{ items: DraftSummary[] }>(`/api/v1/orgs/${orgId}/campaign-drafts`, { token });
      // Blank drafts (nothing filled in) are hidden; with none left, open a fresh wizard.
      const items = visibleDrafts(r.items);
      if (items.length === 0) {
        router.replace(newHref);
        return;
      }
      setDrafts(items);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not load drafts");
      setDrafts([]);
    }
  }, [orgId, token, router, newHref]);

  useEffect(() => {
    void load();
  }, [load]);

  async function discard(id: string) {
    if (!token) return;
    setBusy(true);
    try {
      await api(`/api/v1/orgs/${orgId}/campaign-drafts/${id}`, { method: "DELETE", token });
      const rest = (drafts || []).filter((d) => d.id !== id);
      if (rest.length === 0) router.replace(newHref);
      else setDrafts(rest);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not delete draft");
    } finally {
      setBusy(false);
      setPendingDeleteId("");
    }
  }

  const pending = drafts?.find((d) => d.id === pendingDeleteId);

  return (
    <div className="animate-rise pb-24 sm:pb-0">
      <div className="mb-6 flex flex-wrap items-start justify-between gap-4">
        <div>
          <h1 className="font-display text-3xl font-extrabold tracking-tight md:text-[40px] md:leading-tight">
            Campaign Wizard
          </h1>
          <p className="mt-2 max-w-2xl text-base text-ink-mute">
            Pick up a draft where you left off, or start a new campaign. Drafts save automatically.
          </p>
        </div>
        <Link className="btn-signal hidden sm:inline-flex" href={newHref}>
          + New campaign
        </Link>
      </div>

      {error ? <ErrorBanner message={error} /> : null}

      {drafts === null ? (
        <ul className="grid gap-3 md:grid-cols-2" aria-busy>
          {[0, 1].map((i) => (
            <li key={i} className="panel h-[132px] animate-pulse bg-mist/60" />
          ))}
        </ul>
      ) : drafts.length ? (
        <>
          <p className="label">
            {drafts.length} draft{drafts.length === 1 ? "" : "s"} in progress
          </p>
          <ul className="grid gap-3 md:grid-cols-2">
            {drafts.map((d) => (
              <DraftCard
                key={d.id}
                d={d}
                href={`${pathname}?draft=${encodeURIComponent(d.id)}`}
                busy={busy}
                onDelete={() => setPendingDeleteId(d.id)}
              />
            ))}
          </ul>
        </>
      ) : null}

      {/* Thumb-reach primary action on phones. */}
      <div className="fixed inset-x-0 bottom-0 z-30 border-t border-ink/10 bg-white/95 p-3 backdrop-blur sm:hidden">
        <Link className="btn-signal flex w-full justify-center" href={newHref}>
          + New campaign
        </Link>
      </div>

      <ConfirmDialog
        open={!!pendingDeleteId}
        title="Delete this draft?"
        body={`“${pending?.title || "Untitled campaign"}” will be removed: its answers, audience map and creative choice. Launched campaigns are not affected.`}
        confirmLabel="Delete draft"
        busy={busy}
        onCancel={() => setPendingDeleteId("")}
        onConfirm={() => void discard(pendingDeleteId)}
      />
    </div>
  );
}
