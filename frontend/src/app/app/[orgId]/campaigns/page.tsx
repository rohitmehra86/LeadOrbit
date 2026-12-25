"use client";

import { useEffect, useMemo, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import clsx from "clsx";
import { Facebook, ImageIcon, Instagram, MapPin, Pause, RefreshCw, Users, Wallet } from "lucide-react";
import { api, ApiError } from "@/lib/api";
import { explainReview } from "@/lib/metaReview";
import { useAuth } from "@/lib/auth";
import type { Campaign, DraftSummary } from "@/lib/types";
import { visibleDrafts } from "@/lib/drafts";
import {
  FILTERS,
  PHASES,
  budgetMetricLabel,
  formatCount,
  formatMetricMoney,
  formatMoney,
  matchesFilter,
  placementLabel,
  primaryAction,
  scheduleLabel,
  type CampaignOverview,
  type CampaignPhase,
  type CampaignSummary,
  type PhaseFilter,
} from "@/lib/campaignPhase";
import {
  ConfirmDialog,
  EmptyState,
  ErrorBanner,
  LoadingBlock,
  PageHeader,
  StatusPill,
  ToastStack,
} from "@/components/ui";

type Row = { c: Campaign; s: CampaignSummary | null; phase: CampaignPhase; demo: boolean };

function rowFor(c: Campaign, overview: CampaignOverview | null): Row {
  const id = c.metaCampaignId || "";
  const s = id ? overview?.items[id] ?? null : null;
  const fallback: CampaignPhase = (c.status || "").toLowerCase() === "active" ? "live" : "not_live";
  // A name changed in Ads Manager shows straight away.
  const named = s?.name && s.name !== c.name ? { ...c, name: s.name } : c;
  return { c: named, s, phase: s?.phase ?? fallback, demo: id.startsWith("demo_") };
}

export default function CampaignsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [items, setItems] = useState<Campaign[] | null>(null);
  const [overview, setOverview] = useState<CampaignOverview | null>(null);
  const [overviewLoading, setOverviewLoading] = useState(false);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [resume, setResume] = useState<Row | null>(null);
  const [filter, setFilter] = useState<PhaseFilter>("all");
  const [drafts, setDrafts] = useState<DraftSummary[]>([]);
  const [confirmPauseAll, setConfirmPauseAll] = useState(false);
  const [removedNote, setRemovedNote] = useState("");
  const [toasts, setToasts] = useState<Array<{ id: string; message: string; tone?: "ok" | "error" | "info" }>>([]);

  function toast(message: string, tone: "ok" | "error" | "info" = "ok") {
    const id = String(Date.now());
    setToasts((t) => [...t, { id, message, tone }]);
    setTimeout(() => setToasts((t) => t.filter((x) => x.id !== id)), 4000);
  }

  async function load() {
    if (!token) return;
    const r = await api<{ items: Campaign[] }>(`/api/v1/orgs/${orgId}/campaigns`, { token });
    setItems(r.items);
  }

  /** Live phase/review/spend from Meta — slower, so the list renders first and fills in. */
  async function loadOverview(fresh = false) {
    if (!token) return;
    setOverviewLoading(true);
    try {
      const o = await api<CampaignOverview>(`/api/v1/orgs/${orgId}/campaigns/overview${fresh ? "?refresh=true" : ""}`, {
        token,
        timeoutMs: 60000,
      });
      setOverview(o);
      // Deleted in Ads Manager: LeadOrbit removed them too, so reload the list.
      if (o.removed) {
        setRemovedNote(
          `${o.removed} campaign${o.removed === 1 ? " was" : "s were"} deleted in Meta Ads Manager, so ${o.removed === 1 ? "it was" : "they were"} removed here too. Leads stay in your lead list.`,
        );
        await load();
      }
    } catch {
      /* the list still works from LeadOrbit's saved copy */
    } finally {
      setOverviewLoading(false);
    }
  }

  async function loadDrafts() {
    if (!token) return;
    try {
      const r = await api<{ items: DraftSummary[] }>(`/api/v1/orgs/${orgId}/campaign-drafts`, { token });
      setDrafts(visibleDrafts(r.items));
    } catch {
      /* drafts are optional on this page */
    }
  }

  // Back from deleting a campaign on its page.
  useEffect(() => {
    if (new URLSearchParams(window.location.search).get("deleted") === "1") {
      toast("Campaign deleted from Facebook, Instagram and LeadOrbit");
      window.history.replaceState(null, "", window.location.pathname);
    }
  }, []);

  useEffect(() => {
    load().catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load campaigns"));
    void loadOverview();
    void loadDrafts();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, token]);

  async function setStatus(metaCampaignId: string, status: "ACTIVE" | "PAUSED") {
    if (!token) return;
    setBusy(true);
    setError("");
    try {
      await api(`/api/v1/orgs/${orgId}/meta/campaigns/${encodeURIComponent(metaCampaignId)}/status`, {
        method: "POST",
        token,
        body: { status, confirmActivate: status === "ACTIVE" },
      });
      toast(status === "ACTIVE" ? "Campaign is going live on Meta" : "Campaign paused — nothing is spending");
      setResume(null);
      await Promise.all([load(), loadOverview()]);
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Status update failed");
    } finally {
      setBusy(false);
    }
  }

  const rows = useMemo(() => (items || []).map((c) => rowFor(c, overview)), [items, overview]);
  const counts = useMemo(() => {
    const m: Record<PhaseFilter, number> = { all: 0, not_live: 0, live: 0, attention: 0, ended: 0 };
    rows.forEach((r) => FILTERS.forEach((f) => matchesFilter(r.phase, f.id) && m[f.id]++));
    return m;
  }, [rows]);
  const shown = rows.filter((r) => matchesFilter(r.phase, filter));
  const running = rows.filter((r) => !r.demo && r.c.metaCampaignId && (r.phase === "live" || r.phase === "in_review"));

  /** Emergency stop: pause every running campaign, one by one, and say how it went. */
  async function pauseAll() {
    if (!token) return;
    setBusy(true);
    setError("");
    let ok = 0;
    const failed: string[] = [];
    for (const r of running) {
      try {
        await api(`/api/v1/orgs/${orgId}/meta/campaigns/${encodeURIComponent(r.c.metaCampaignId!)}/status`, {
          method: "POST",
          token,
          body: { status: "PAUSED", confirmActivate: false },
        });
        ok++;
      } catch {
        failed.push(r.c.name);
      }
    }
    setConfirmPauseAll(false);
    if (ok) toast(`${ok} ad${ok === 1 ? "" : "s"} paused. Nothing is spending on ${ok === 1 ? "it" : "them"} now.`);
    if (failed.length) setError(`Couldn't pause: ${failed.join(", ")}. Try again, or pause it in Meta Ads Manager.`);
    await Promise.all([load(), loadOverview()]);
    setBusy(false);
  }
  const href = (id: string) => `/app/${orgId}/campaigns/${encodeURIComponent(id)}`;

  return (
    <div>
      <PageHeader
        title="Campaigns"
        subtitle="Every ad you publish to Facebook and Instagram. New ads stay paused until you review them and go live."
        actions={
          <>
            <button
              type="button"
              className="btn-ghost"
              onClick={() => void Promise.all([load(), loadOverview(true)])}
              disabled={overviewLoading}
            >
              <RefreshCw size={14} className={overviewLoading ? "animate-spin" : ""} /> Refresh
            </button>
            {running.length > 1 ? (
              <button type="button" className="btn-ghost border-danger/40 text-danger" disabled={busy} onClick={() => setConfirmPauseAll(true)}>
                <Pause size={14} /> Pause all live ads
              </button>
            ) : null}
            <Link className="btn-signal" href={`/app/${orgId}/wizard?new=1`}>
              + New campaign
            </Link>
          </>
        }
      />
      {error ? <ErrorBanner message={error} /> : null}
      {removedNote ? (
        <div className="mb-4 rounded-xl border border-slate-line bg-electric-mist px-4 py-2.5 text-sm text-ink">{removedNote}</div>
      ) : null}
      {overview?.staleWarning ? (
        <div className="mb-4 rounded-xl border border-amber-300 bg-amber-50 px-4 py-2.5 text-sm text-amber-950">
          {overview.staleWarning}
        </div>
      ) : null}
      {overview?.cachedAt ? (
        <p className="-mt-2 mb-3 text-xs text-slate-mute">
          Numbers from Meta, updated {new Date(overview.cachedAt).toLocaleTimeString("en-IN", { hour: "numeric", minute: "2-digit" })}.
          Press Refresh for the latest.
        </p>
      ) : null}
      {overview?.warning ? (
        <div className="mb-4 rounded-xl border border-amber-300 bg-amber-50 px-4 py-2.5 text-sm text-amber-950">
          {overview.warning}
        </div>
      ) : null}
      {drafts.length > 0 ? (
        <Link
          href={`/app/${orgId}/wizard`}
          className="panel mb-5 flex items-center justify-between gap-3 px-4 py-3 transition hover:border-signal/50"
        >
          <span className="font-semibold">
            {drafts.length} unpublished draft{drafts.length === 1 ? "" : "s"}
          </span>
          <span className="text-sm font-semibold text-signal-dim">Continue →</span>
        </Link>
      ) : null}

      {items === null ? (
        <LoadingBlock />
      ) : items.length === 0 ? (
        <EmptyState
          title="No campaigns yet"
          body="Use the Campaign Wizard to create an ad for one of your properties. It's published paused, so you can review it before it goes live."
          action={
            <Link className="btn-signal" href={`/app/${orgId}/wizard`}>
              Open Campaign Wizard
            </Link>
          }
        />
      ) : (
        <>
          <div className="-mx-4 mb-4 flex gap-1.5 overflow-x-auto px-4 pb-1 sm:mx-0 sm:px-0" role="tablist">
            {FILTERS.map((f) => (
              <button
                key={f.id}
                type="button"
                role="tab"
                aria-selected={filter === f.id}
                onClick={() => setFilter(f.id)}
                className={clsx(
                  "shrink-0 rounded-full border px-3 py-1.5 text-sm font-semibold transition",
                  filter === f.id
                    ? "border-electric bg-electric text-white"
                    : "border-slate-line bg-white text-ink hover:border-electric/50",
                )}
              >
                {f.label}
                <span className={clsx("ml-1.5 text-xs", filter === f.id ? "text-white/80" : "text-slate-mute")}>
                  {counts[f.id]}
                </span>
              </button>
            ))}
          </div>

          {shown.length === 0 ? (
            <p className="panel px-4 py-8 text-center text-sm text-slate-mute">No campaigns in this group.</p>
          ) : (
            <ul className="space-y-3">
              {shown.map((r) => (
                <CampaignCard
                  key={r.c.id}
                  row={r}
                  instagram={overview?.instagram}
                  loadingLive={overviewLoading && !overview}
                  href={r.c.metaCampaignId ? href(r.c.metaCampaignId) : null}
                  busy={busy}
                  onPause={() => void setStatus(r.c.metaCampaignId!, "PAUSED")}
                  onResume={() => setResume(r)}
                />
              ))}
            </ul>
          )}
        </>
      )}

      <ConfirmDialog
        open={!!resume}
        title="Resume this campaign?"
        body={
          resume
            ? `${resume.c.name} starts spending again: up to ${formatMoney(
                resume.s?.budgetAmount ?? resume.c.budgetAmount,
                resume.c.currency || "INR",
              )}${resume.s?.budgetType === "lifetime" ? " in total" : " a day"} on ${placementLabel(resume.s?.placements, resume.s?.reelsOnly)}.`
            : ""
        }
        confirmLabel="Resume campaign"
        busy={busy}
        onCancel={() => setResume(null)}
        onConfirm={() => resume && void setStatus(resume.c.metaCampaignId!, "ACTIVE")}
      />
      <ConfirmDialog
        open={confirmPauseAll}
        title={`Pause all ${running.length} live ads?`}
        body="They all stop showing within a few minutes and stop spending money. Leads you already got stay in LeadOrbit. You can turn each one back on from its card."
        confirmLabel="Pause all"
        danger
        busy={busy}
        onCancel={() => setConfirmPauseAll(false)}
        onConfirm={() => void pauseAll()}
      />
      <ToastStack items={toasts} onDismiss={(id) => setToasts((t) => t.filter((x) => x.id !== id))} />
    </div>
  );
}

function CampaignCard({
  row,
  instagram,
  loadingLive,
  href,
  busy,
  onPause,
  onResume,
}: {
  row: Row;
  instagram?: string | null;
  loadingLive: boolean;
  href: string | null;
  busy: boolean;
  onPause: () => void;
  onResume: () => void;
}) {
  const { c, s, phase, demo } = row;
  const p = PHASES[phase];
  const action = primaryAction(phase);
  const currency = c.currency || "INR";
  const placements = s?.placements ?? [];
  const onFb = placements.length === 0 || placements.includes("facebook");
  const onIg = placements.length === 0 ? Boolean(instagram) : placements.includes("instagram");
  const when = scheduleLabel(s?.startTime, s?.endTime);
  const area = [c.geo, s?.radiusKm ? `${s.radiusKm} km` : null, s && (s.areaCount ?? 0) > 1 ? `+${(s.areaCount ?? 1) - 1} more` : null]
    .filter(Boolean)
    .join(" · ");

  return (
    <li className="panel flex flex-col gap-4 p-4 sm:flex-row sm:items-center">
      <Link
        href={href || "#"}
        aria-label={`Open ${c.name}`}
        className="relative h-40 w-full shrink-0 overflow-hidden rounded-lg bg-electric-mist sm:h-24 sm:w-24"
      >
        {s?.thumbnailUrl ? (
          // eslint-disable-next-line @next/next/no-img-element -- Meta CDN URLs, short-lived
          <img src={s.thumbnailUrl} alt="" className="h-full w-full object-cover" />
        ) : (
          <span className="flex h-full w-full items-center justify-center text-slate-mute">
            <ImageIcon size={22} />
          </span>
        )}
      </Link>

      <div className="min-w-0 flex-1 space-y-2">
        <div className="flex flex-wrap items-center gap-2">
          <StatusPill tone={p.tone}>{demo ? `Demo · ${p.label}` : p.label}</StatusPill>
          {phase === "not_live" && s?.review === "pending" ? <StatusPill tone="info">Meta reviewing</StatusPill> : null}
          {loadingLive ? <span className="text-xs text-slate-mute">checking Meta…</span> : null}
          <span className="ml-auto inline-flex items-center gap-1 text-slate-mute" title={placementLabel(placements, s?.reelsOnly)}>
            {onFb ? <Facebook size={15} className="text-[#1877F2]" aria-label="Facebook" /> : null}
            {onIg ? <Instagram size={15} className="text-[#E4405F]" aria-label="Instagram" /> : null}
            {onIg && instagram ? <span className="text-xs">@{instagram.replace(/^@/, "")}</span> : null}
            {s?.reelsOnly ? (
              <span className="rounded-full bg-ink/10 px-2 py-0.5 text-[10px] font-bold uppercase text-ink">Reels</span>
            ) : null}
          </span>
        </div>

        {href ? (
          <Link href={href} className="block break-words font-semibold text-ink hover:text-electric">
            {c.name}
          </Link>
        ) : (
          <p className="break-words font-semibold text-ink">{c.name}</p>
        )}

        <p className="flex flex-wrap gap-x-4 gap-y-1 text-sm text-slate-mute">
          <span className="inline-flex items-center gap-1">
            <Wallet size={14} /> {budgetMetricLabel(s?.live ? s.budgetAmount : null, s?.budgetType, currency)}
          </span>
          {area ? (
            <span className="inline-flex items-center gap-1">
              <MapPin size={14} /> {area}
            </span>
          ) : null}
          {when ? <span>{when}</span> : null}
        </p>

        <dl className="grid grid-cols-2 gap-x-4 gap-y-2 rounded-xl bg-slate-50 px-3 py-2 sm:grid-cols-3">
          <Metric label="Link clicks" value={formatCount(s?.live ? s.linkClicks : null)} />
          <Metric label="CPC (cost per link click)" value={formatMetricMoney(s?.live ? s.costPerLinkClick : null, currency)} />
          <Metric
            label="Results"
            value={formatCount(s?.live ? s.results : null)}
            hint={s?.live && s.results != null ? s.resultLabel : null}
          />
          <Metric label="Cost per result" value={formatMetricMoney(s?.live ? s.costPerResult : null, currency)} />
          <Metric label="Budget" value={budgetMetricLabel(s?.live ? s.budgetAmount : null, s?.budgetType, currency)} />
          <Metric label="Amount spent" value={formatMetricMoney(s?.live ? s.spend : null, currency)} />
        </dl>

        {s && s.leads > 0 ? (
          <p className="flex flex-wrap gap-x-4 gap-y-1 text-sm">
            <span className="inline-flex items-center gap-1">
              <Users size={14} className="text-slate-mute" />
              <span className="font-semibold text-ink">{s.leads}</span>
              <span className="text-slate-mute">lead{s.leads === 1 ? "" : "s"}</span>
            </span>
            {s.reach ? <span className="text-slate-mute">{s.reach.toLocaleString()} people reached</span> : null}
          </p>
        ) : s?.reach ? (
          <p className="text-sm text-slate-mute">{s.reach.toLocaleString()} people reached</p>
        ) : null}

        {phase === "rejected" && s?.reviewMessages?.length ? (
          <p className="text-sm text-danger">
            {explainReview(s.reviewMessages[0]).title}. Open the campaign to see how to fix it.
          </p>
        ) : (
          <p className="text-xs text-slate-mute">{p.hint}</p>
        )}
      </div>

      <div className="flex shrink-0 flex-row gap-2 sm:flex-col sm:items-stretch">
        {href ? (
          <Link
            href={href}
            className={clsx(
              "flex-1 justify-center text-center sm:flex-none",
              action.style === "signal" ? "btn-signal" : "btn-ghost",
              action.style === "danger" && "border-danger/40 text-danger",
            )}
          >
            {action.label}
          </Link>
        ) : (
          <span className="text-xs text-slate-mute">Saved locally only</span>
        )}
        {!demo && c.metaCampaignId && (phase === "live" || phase === "in_review") ? (
          <button type="button" className="btn-ghost flex-1 sm:flex-none" disabled={busy} onClick={onPause}>
            Pause
          </button>
        ) : null}
        {!demo && c.metaCampaignId && phase === "paused" ? (
          <button type="button" className="btn-ghost flex-1 sm:flex-none" disabled={busy} onClick={onResume}>
            Resume
          </button>
        ) : null}
      </div>
    </li>
  );
}

function Metric({ label, value, hint }: { label: string; value: string; hint?: string | null }) {
  return (
    <div>
      <dt className="text-[11px] font-semibold uppercase tracking-wide text-slate-mute">{label}</dt>
      <dd className="text-sm font-semibold text-ink">{value}</dd>
      {hint ? <dd className="text-[11px] text-slate-mute">{hint}</dd> : null}
    </div>
  );
}
