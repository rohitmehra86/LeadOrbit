"use client";

import { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import {
  AlertTriangle,
  ArrowRight,
  CheckCircle2,
  ChevronDown,
  ExternalLink,
  Info,
  RefreshCw,
  TrendingDown,
  TrendingUp,
  Minus,
  Pause,
  Wallet,
  XCircle,
} from "lucide-react";
import { api, ApiError } from "@/lib/api";
import { funnelSteps, hasFollowUp } from "@/lib/leadFunnel";
import {
  type HealthAction,
  type HealthTip,
  type HealthTone,
  type Performance,
  type QuickAction,
  bestDesign,
  compactCount,
  costPerResult,
  costRating,
  daysLeft,
  daysOfFunds,
  formatAmount,
  formatSpend,
  funnel,
  healthTips,
  moneyStatus,
  platformName,
  platformSummary,
  quickActions,
  results,
  trend,
  verdict,
} from "@/lib/campaignHealth";

const TONE = {
  good: { box: "border-emerald-200 bg-emerald-50 text-emerald-950", text: "text-emerald-700", Icon: CheckCircle2 },
  info: { box: "border-slate-line bg-electric-mist text-ink", text: "text-slate-mute", Icon: Info },
  warn: { box: "border-amber-300 bg-amber-50 text-amber-950", text: "text-amber-700", Icon: AlertTriangle },
  bad: { box: "border-red-300 bg-red-50 text-red-950", text: "text-red-700", Icon: XCircle },
} as const;

const ACTION_LABEL: Record<HealthAction, string> = {
  billing: "Open Meta billing",
  budget: "Change budget",
  dates: "Change end date",
  audience: "Change area",
  creative: "Edit the ad",
  leads: "Open leads",
  comments: "Answer comments",
};

const RANK: Record<HealthTone, number> = { bad: 0, warn: 1, good: 2, info: 3 };

const shortDate = (iso: string) => new Date(iso).toLocaleDateString("en-IN", { day: "numeric", month: "short" });

/** A big report-card number: label, value, and one plain line under it. */
function Tile({
  label,
  value,
  sub,
  badge,
}: {
  label: string;
  value: string;
  sub?: React.ReactNode;
  badge?: { tone: HealthTone; word: string } | null;
}) {
  return (
    <div className="rounded-2xl border border-ink/10 bg-white p-3.5">
      <p className="text-sm text-slate-mute">{label}</p>
      <p className="mt-1 flex flex-wrap items-baseline gap-2">
        <span className="text-2xl font-bold text-ink sm:text-3xl">{value}</span>
        {badge ? (
          <span className={`rounded-full px-2 py-0.5 text-xs font-semibold ${badge.tone === "warn" ? "bg-amber-100 text-amber-900" : "bg-emerald-100 text-emerald-900"}`}>
            {badge.word}
          </span>
        ) : null}
      </p>
      {sub ? <p className="mt-1 text-xs text-slate-mute">{sub}</p> : null}
    </div>
  );
}

function Row({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="flex justify-between gap-3 py-1.5">
      <dt className="text-slate-mute">{label}</dt>
      <dd className="text-right font-semibold text-ink">{children}</dd>
    </div>
  );
}

/**
 * "How is my business doing?" for a dealer who doesn't know ad terms. One screen:
 * 1. one sentence: is it working? 2. four big numbers (leads, spent, cost per lead, days left)
 * 3. the journey in one line (saw → tapped → left number) 4. the one thing to do next
 * 5. payments in one line 6. two or three "good to know" lines. Everything else is folded
 * into "See full details". Before go-live (paused, nothing spent) it is only a money check.
 */
export function PerformancePanel({
  orgId,
  token,
  metaCampaignId,
  active,
  rejected = false,
  onPause,
  refreshKey = 0,
  onChanged,
}: {
  orgId: string;
  token: string;
  metaCampaignId: string;
  /** The campaign is switched on. */
  active: boolean;
  /** Meta rejected the ad: it can't run until fixed. */
  rejected?: boolean;
  /** Show a pause button (the page asks to confirm). */
  onPause?: () => void;
  /** Change to reload (e.g. after an edit). */
  refreshKey?: number;
  /** Called after a one-tap fix changed the campaign on Meta. */
  onChanged?: () => void;
}) {
  const [p, setP] = useState<Performance | null>(null);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  const [moreTips, setMoreTips] = useState(false);
  const [applying, setApplying] = useState("");
  const [done, setDone] = useState("");
  const [openComments, setOpenComments] = useState(0);
  const [updatedAt, setUpdatedAt] = useState<Date | null>(null);

  /** `fresh` = the user pressed Refresh: ask Meta now instead of using the saved copy. */
  const load = useCallback(async (fresh = false) => {
    setLoading(true);
    setError("");
    try {
      const r = await api<Performance>(
        `/api/v1/orgs/${orgId}/campaigns/${encodeURIComponent(metaCampaignId)}/performance${fresh ? "?refresh=true" : ""}`,
        { token },
      );
      setP(r);
      setUpdatedAt(r.cachedAt ? new Date(r.cachedAt) : new Date());
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Couldn't read results from Meta.");
    } finally {
      setLoading(false);
    }
    // Unanswered comments are a lost-lead risk: count them for the suggestions.
    try {
      const c = await api<{ items: { replied: boolean }[] }>(
        `/api/v1/orgs/${orgId}/comments?campaignId=${encodeURIComponent(metaCampaignId)}`,
        { token },
      );
      setOpenComments(c.items.filter((x) => !x.replied).length);
    } catch {
      setOpenComments(0);
    }
  }, [orgId, token, metaCampaignId]);

  useEffect(() => {
    void load();
  }, [load, refreshKey]);

  async function apply(q: QuickAction) {
    setApplying(q.kind);
    setError("");
    try {
      await api(`/api/v1/orgs/${orgId}/campaigns/${encodeURIComponent(metaCampaignId)}`, {
        method: "PUT",
        token,
        body: q.kind === "budget" ? { budgetAmount: q.budgetAmount } : { endTime: q.endTime },
      });
      setDone(q.kind === "budget" ? `Daily budget is now ${formatAmount(q.budgetAmount, p?.currency)}.` : "The ad now runs 7 more days.");
      onChanged?.();
      void load();
    } catch (e) {
      setError(
        e instanceof ApiError && e.status === 403
          ? "Only an owner or manager can change budget and dates."
          : e instanceof ApiError
            ? e.message
            : "Couldn't save the change. Try again.",
      );
    } finally {
      setApplying("");
    }
  }

  if (!p) {
    return (
      <section className="panel p-4 text-sm text-slate-mute sm:p-5">
        {error ? <p className="text-danger">{error}</p> : "Reading results from Meta…"}
      </section>
    );
  }

  const t = p.totals;
  const b = p.budget;
  const a = p.account;
  const money = (x: number) => formatAmount(x, p.currency || "INR");
  const spentKnown = t?.spend != null && Number.isFinite(t.spend);
  const spent = spentKnown ? t!.spend! : 0;
  const n = results(p.leads, t);
  const leadsToday = results(0, p.today);
  const cpl = costPerResult(spent, n);
  const preLaunch = !active && spentKnown && spent === 0;
  const v = rejected
    ? {
        tone: "bad" as const,
        title: "Meta stopped this ad",
        detail: "Nobody is seeing it and nothing is spending. Fix the reason shown above and save. Meta checks it again, usually within a day.",
      }
    : verdict(p, active);
  const V = TONE[v.tone];
  const steps = funnel(p);
  const quick = quickActions(p, active);
  const pay = moneyStatus(p);
  const tips: HealthTip[] = [
    ...(openComments > 0
      ? [
          {
            id: "comments",
            tone: "warn" as const,
            title: `${openComments} comment${openComments === 1 ? "" : "s"} waiting for a reply`,
            body: "People asking “price?” or “location?” in comments are buyers. Reply within an hour.",
            action: "comments" as const,
          },
        ]
      : []),
    ...healthTips(p, active).filter(
      (tip) =>
        // The payment line and one-tap buttons already say these.
        !(pay && pay.tone !== "good" && ["account", "no-payment", "funds"].includes(tip.id)) &&
        !(tip.id === "ending" && quick.some((q) => q.kind === "extend")) &&
        !(tip.id === "cpl-good" && quick.some((q) => q.kind === "budget")),
    ),
  ].sort((x, y) => RANK[x.tone] - RANK[y.tone]);
  const [topTip, ...otherTips] = tips;
  const tr = trend(p);
  const where = platformSummary(p);
  const best = bestDesign(p);
  const bestHasLeads = !!best && best.metaLeads + best.chats > 0;
  const bestIndex = best ? (p.designs || []).findIndex((d) => d.adId === best.adId) : -1;
  const left = daysLeft(b?.endTime);
  const ended = !!b?.endTime && left === 0;
  const fundDays = daysOfFunds(a, b);

  function act(action: HealthAction) {
    if (action === "billing" && a?.billingUrl) window.open(a.billingUrl, "_blank", "noopener");
    else if (action === "leads") window.location.assign(`/app/${orgId}/leads`);
    else if (action === "comments") document.getElementById("comments-title")?.scrollIntoView({ behavior: "smooth" });
    else document.getElementById("edit-ad")?.scrollIntoView({ behavior: "smooth" });
  }

  function tipCard(tip: HealthTip, big = false) {
    const s = TONE[tip.tone];
    return (
      <div key={tip.id} className={`flex items-start gap-3 rounded-xl border ${big ? "px-4 py-3" : "px-3 py-2.5"} text-sm ${s.box}`}>
        <s.Icon size={big ? 20 : 18} className="mt-0.5 shrink-0" aria-hidden />
        <div className="min-w-0 flex-1">
          <p className={big ? "text-base font-semibold" : "font-semibold"}>{tip.title}</p>
          <p className="mt-0.5">{tip.body}</p>
          {tip.action && (tip.action !== "billing" || a?.billingUrl) ? (
            <button type="button" className={big ? "btn-primary mt-2" : "mt-1 font-semibold underline"} onClick={() => act(tip.action!)}>
              {ACTION_LABEL[tip.action]}
            </button>
          ) : null}
        </div>
      </div>
    );
  }

  // "Good to know": at most three short lines.
  const notes: { key: string; icon: React.ReactNode; text: React.ReactNode }[] = [];
  if (!preLaunch && tr) {
    const TrendIcon = tr.direction === "better" ? TrendingUp : tr.direction === "worse" ? TrendingDown : Minus;
    notes.push({
      key: "trend",
      icon: <TrendIcon size={18} className={tr.direction === "better" ? "text-emerald-700" : tr.direction === "worse" ? "text-amber-700" : "text-slate-mute"} aria-hidden />,
      text: tr.text,
    });
  }
  if (!preLaunch && where) notes.push({ key: "where", icon: <Info size={18} className="text-slate-mute" aria-hidden />, text: where });
  if (!preLaunch && best && bestHasLeads) {
    notes.push({
      key: "best",
      icon: best.imageUrl ? (
        // eslint-disable-next-line @next/next/no-img-element -- Meta CDN thumbnail
        <img src={best.imageUrl} alt="" className="h-9 w-9 shrink-0 rounded-md object-cover" />
      ) : (
        <Info size={18} className="text-slate-mute" aria-hidden />
      ),
      text: (
        <>
          Design {bestIndex + 1} brings the most leads ({best.metaLeads + best.chats}). Use a photo like it in your next ad.
        </>
      ),
    });
  }

  return (
    <section className="panel space-y-4 p-4 sm:p-5" aria-labelledby="perf-title">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <div>
          <h2 id="perf-title" className="section-title">
            {preLaunch ? "Money check before you go live" : "Your ad results"}
            {p.demo ? <span className="ml-2 text-sm font-normal text-slate-mute">(demo numbers)</span> : null}
          </h2>
          {updatedAt ? (
            <p className="text-xs text-slate-mute">
              Updated {updatedAt.toLocaleTimeString("en-IN", { hour: "numeric", minute: "2-digit" })}. Meta can take up to an hour to count new results.
            </p>
          ) : null}
        </div>
        <button type="button" className="btn-ghost" disabled={loading} onClick={() => void load(true)}>
          <RefreshCw size={15} className={loading ? "animate-spin" : ""} /> Refresh
        </button>
      </div>

      {/* 1. Is it working? */}
      <div className={`flex flex-wrap items-start gap-3 rounded-2xl border px-4 py-4 sm:flex-nowrap ${V.box}`}>
        <V.Icon size={28} className="mt-0.5 shrink-0" aria-hidden />
        <div className="min-w-0 flex-1">
          <p className="text-lg font-bold leading-snug sm:text-xl">{v.title}</p>
          <p className="mt-1 text-sm">{v.detail}</p>
        </div>
        {active && onPause ? (
          <button
            type="button"
            className={`btn-ghost shrink-0 bg-white ${v.tone === "bad" || v.tone === "warn" ? "border-danger/40 text-danger" : ""}`}
            onClick={onPause}
          >
            <Pause size={15} aria-hidden /> {v.tone === "bad" || v.tone === "warn" ? "Pause to stop spending" : "Pause ad"}
          </button>
        ) : null}
      </div>

      {error ? <p className="text-sm text-danger">{error}</p> : null}
      {done ? <p className="rounded-lg bg-emerald-50 px-3 py-2 text-sm text-emerald-900">✓ {done}</p> : null}
      {p.staleWarning ? <p className="rounded-lg bg-amber-50 px-3 py-2 text-sm text-amber-950">{p.staleWarning}</p> : null}
      {p.warnings.map((w) => (
        <p key={w} className="rounded-lg bg-amber-50 px-3 py-2 text-sm text-amber-950">
          {w}
        </p>
      ))}

      {/* 2. Four big numbers */}
      {preLaunch ? null : (
        <div className="grid grid-cols-2 gap-3 md:grid-cols-4">
          <Tile
            label="Leads"
            value={String(n)}
            sub={
              <>
                {leadsToday > 0 ? `${leadsToday} today · ` : "People who shared their number · "}
                {n > 0 ? (
                  <Link href={`/app/${orgId}/leads`} className="font-semibold text-electric underline">
                    See them
                  </Link>
                ) : null}
              </>
            }
          />
          <Tile
            label="Money spent"
            value={formatSpend(t?.spend, p.currency || "INR")}
            sub={`${formatSpend(p.today?.spend, p.currency || "INR")} today${b?.type === "daily" ? ` · budget ${money(b.amount)}/day` : ""}`}
          />
          <Tile
            label="Cost of one lead"
            value={cpl != null ? money(Math.round(cpl)) : "—"}
            badge={costRating(cpl, n)}
            sub={cpl != null ? "Property ads usually: ₹150–600" : "Shows once you get a lead"}
          />
          <Tile
            label={ended ? "Finished" : "Days left"}
            value={ended ? shortDate(b!.endTime!) : left != null ? String(left) : "No end"}
            sub={ended ? "The ad has stopped" : b?.endTime ? `Ends ${shortDate(b.endTime)}` : "Runs till you stop it"}
          />
        </div>
      )}

      {/* 3. The journey in one line */}
      {preLaunch || !(t?.reach) ? null : (
        <div className="flex flex-wrap items-center gap-x-2 gap-y-1 rounded-xl bg-mist px-4 py-3 text-sm text-ink">
          {steps.map((s, i) => (
            <span key={s.label} className="inline-flex items-center gap-2">
              <span>
                <b className="text-base">{compactCount(s.value)}</b> {s.label}
              </span>
              {i < steps.length - 1 ? <ArrowRight size={16} className="text-slate-mute" aria-hidden /> : null}
            </span>
          ))}
        </div>
      )}

      {/* 3b. From ad to deal: what Meta can't see. Our CRM stages. */}
      {preLaunch || p.leads <= 0 ? null : (
        <div className="rounded-xl border border-ink/10 p-4">
          <p className="text-sm font-semibold text-ink">From ad to deal</p>
          <ol className="mt-2 grid grid-cols-2 gap-3 md:grid-cols-4">
            {funnelSteps(p.funnel ?? { leads: p.leads, contacted: 0, siteVisits: 0, deals: 0 }, t?.spend).map((s) => (
              <li key={s.key}>
                <p className="text-2xl font-bold text-ink">{s.count}</p>
                <p className="text-sm text-slate-mute">{s.label}</p>
                <p className="text-xs text-ink">{s.costEach != null ? `${money(Math.round(s.costEach))} each` : "\u00a0"}</p>
              </li>
            ))}
          </ol>
          <p className="mt-3 text-xs text-slate-mute">
            {hasFollowUp(p.funnel)
              ? "From your CRM stages. Each update is also sent to Meta, so it looks for more people like the ones who visit and buy."
              : "Mark leads as Contacted, Site visit or Won to see what each site visit and deal really costs. LeadOrbit also tells Meta, so it finds more buyers like them."}{" "}
            <Link href={`/app/${orgId}/crm`} className="font-semibold text-electric underline">
              Open CRM Pipeline
            </Link>
          </p>
        </div>
      )}

      {/* 4. The one thing to do next */}
      {topTip || quick.length ? (
        <div className="space-y-2">
          <p className="text-sm font-semibold text-ink">{preLaunch ? "Before going live" : "What to do next"}</p>
          {quick.length ? (
            <div className="flex flex-wrap gap-2">
              {quick.map((q) => (
                <button key={q.kind} type="button" className="btn-signal" disabled={!!applying} onClick={() => void apply(q)}>
                  {applying === q.kind ? "Saving…" : q.label}
                </button>
              ))}
            </div>
          ) : null}
          {topTip ? tipCard(topTip, true) : null}
          {otherTips.length ? (
            <>
              <button type="button" className="inline-flex items-center gap-1 text-sm font-semibold text-electric" onClick={() => setMoreTips((x) => !x)}>
                <ChevronDown size={16} className={moreTips ? "rotate-180" : ""} aria-hidden />
                {moreTips ? "Hide other ideas" : `${otherTips.length} more idea${otherTips.length === 1 ? "" : "s"}`}
              </button>
              {moreTips ? (
                <div className="space-y-2">
                  {otherTips.map((tip) => tipCard(tip))}
                </div>
              ) : null}
            </>
          ) : null}
        </div>
      ) : null}

      {/* 5. Payments in one line */}
      {pay ? (
        <div className={`flex flex-wrap items-center gap-2 rounded-xl border px-4 py-2.5 text-sm ${pay.tone === "good" ? "border-ink/10" : TONE[pay.tone].box}`}>
          <Wallet size={18} className={TONE[pay.tone].text} aria-hidden />
          <span className="flex-1">
            {pay.tone === "good" && preLaunch ? "You can go live. " : ""}
            {pay.text}
          </span>
          {a?.billingUrl && pay.tone !== "good" ? (
            <a className="btn-primary" href={a.billingUrl} target="_blank" rel="noopener noreferrer">
              {pay.tone === "bad" ? "Fix payment" : "Add money"}
            </a>
          ) : null}
        </div>
      ) : null}

      {/* 6. Good to know */}
      {notes.length ? (
        <div>
          <p className="mb-1.5 text-sm font-semibold text-ink">Good to know</p>
          <ul className="space-y-2">
            {notes.slice(0, 3).map((x) => (
              <li key={x.key} className="flex items-center gap-2.5 text-sm text-ink">
                {x.icon}
                <span>{x.text}</span>
              </li>
            ))}
          </ul>
        </div>
      ) : null}

      {/* Everything else, folded away */}
      {preLaunch ? null : (
        <details className="rounded-xl border border-ink/10 px-4 py-2.5 text-sm">
          <summary className="cursor-pointer select-none font-semibold text-ink">See full details</summary>

          <div className="mt-3 grid gap-x-8 sm:grid-cols-2">
            <dl className="divide-y divide-ink/10">
              <Row label="Times the ad was shown">{compactCount(t?.impressions ?? 0)}</Row>
              <Row label="Different people who saw it">{compactCount(t?.reach ?? 0)}</Row>
              <Row label="Times each person saw it">{t?.frequency ? `${t.frequency.toFixed(1)} on average` : "—"}</Row>
              <Row label="Taps on the ad">
                {compactCount(t?.clicks ?? 0)}
                {t?.ctr ? <span className="font-normal text-slate-mute"> ({t.ctr.toFixed(2)}% of views)</span> : null}
              </Row>
              <Row label="WhatsApp chats started">{t?.chats ?? 0}</Row>
              <Row label="Cost to show the ad 1,000 times">{t?.cpm ? money(t.cpm) : "—"}</Row>
            </dl>
            <dl className="divide-y divide-ink/10">
              {b?.remaining != null ? (
                <Row label={b.type === "daily" ? "Left of today's budget" : "Budget left"}>
                  {money(b.remaining)} <span className="font-normal text-slate-mute">of {money(b.amount)}</span>
                </Row>
              ) : null}
              {a ? <Row label="Ad account">{a.statusText}</Row> : null}
              {a?.available != null ? (
                <Row label="Prepaid balance">
                  {money(a.available)}
                  {fundDays != null ? <span className="font-normal text-slate-mute"> · ~{fundDays} days</span> : null}
                </Row>
              ) : a ? (
                <Row label="Pays with">{a.funding || "No payment method"}</Row>
              ) : null}
              {a && a.balanceDue > 0 ? <Row label="Bill due to Meta">{money(a.balanceDue)}</Row> : null}
              {a?.spendCapLeft != null ? <Row label="Account spending limit left">{money(a.spendCapLeft)}</Row> : null}
              {a?.billingUrl ? (
                <div className="py-1.5">
                  <a className="inline-flex items-center gap-1 font-semibold text-electric" href={a.billingUrl} target="_blank" rel="noopener noreferrer">
                    <ExternalLink size={14} /> Open Meta billing
                  </a>
                </div>
              ) : null}
            </dl>
          </div>

          {(p.platforms || []).some((r) => r.impressions > 0) ? (
            <div className="mt-4">
              <p className="mb-1.5 font-semibold text-ink">Facebook and Instagram</p>
              <div className="flex flex-wrap gap-2">
                {(p.platforms || []).filter((r) => r.impressions > 0).map((r) => (
                  <span key={r.platform} className="rounded-full border border-ink/10 px-3 py-1 text-xs text-slate-mute">
                    <b className="text-ink">{platformName(r.platform)}</b>: {r.metaLeads + r.chats} leads · {compactCount(r.reach)} people · {formatSpend(r.spend, p.currency || "INR")}
                  </span>
                ))}
              </div>
            </div>
          ) : null}

          {(p.designs || []).length > 1 ? (
            <div className="mt-4">
              <p className="mb-1.5 font-semibold text-ink">Your designs</p>
              <div className="flex flex-wrap gap-3">
                {(p.designs || []).map((d, i) => {
                  const win = bestHasLeads && d.adId === best!.adId;
                  return (
                    <div key={d.adId} className={`w-[120px] rounded-xl border p-2 ${win ? "border-signal-dim ring-2 ring-signal/40" : "border-ink/10"}`}>
                      {d.imageUrl ? (
                        // eslint-disable-next-line @next/next/no-img-element -- Meta CDN thumbnail
                        <img src={d.imageUrl} alt={`Design ${i + 1}`} className="aspect-[4/5] w-full rounded-lg bg-mist object-cover" />
                      ) : (
                        <div className="flex aspect-[4/5] w-full items-center justify-center rounded-lg bg-mist text-xs text-slate-mute">Design {i + 1}</div>
                      )}
                      <p className="mt-1.5 text-xs font-semibold text-ink">
                        {win ? "★ Best · " : ""}
                        {d.metaLeads + d.chats} lead{d.metaLeads + d.chats === 1 ? "" : "s"}
                      </p>
                      <p className="text-xs text-slate-mute">
                        {compactCount(d.impressions)} views · {d.clicks} taps
                      </p>
                    </div>
                  );
                })}
              </div>
            </div>
          ) : null}

          {p.days.length ? (
            <div className="mt-4 overflow-x-auto">
              <p className="mb-1 font-semibold text-ink">Day by day</p>
              <table className="w-full min-w-[420px] text-left">
                <thead className="text-xs text-slate-mute">
                  <tr>
                    <th className="py-1 pr-3 font-semibold">Day</th>
                    <th className="py-1 pr-3 text-right font-semibold">Spent</th>
                    <th className="py-1 pr-3 text-right font-semibold">Shown</th>
                    <th className="py-1 pr-3 text-right font-semibold">Taps</th>
                    <th className="py-1 text-right font-semibold">Leads</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-ink/10">
                  {p.days.map((d) => (
                    <tr key={d.date}>
                      <td className="py-1.5 pr-3">
                        {new Date(`${d.date}T00:00:00`).toLocaleDateString("en-IN", { weekday: "short", day: "numeric", month: "short" })}
                      </td>
                      <td className="py-1.5 pr-3 text-right tabular-nums">{formatSpend(d.spend, p.currency || "INR")}</td>
                      <td className="py-1.5 pr-3 text-right tabular-nums">{compactCount(d.impressions)}</td>
                      <td className="py-1.5 pr-3 text-right tabular-nums">{d.clicks}</td>
                      <td className="py-1.5 text-right tabular-nums">{d.metaLeads + d.chats}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              <p className="mt-1 text-xs text-slate-mute">Daily leads are Meta&apos;s count. Your lead list in LeadOrbit is the full record.</p>
            </div>
          ) : null}
        </details>
      )}
    </section>
  );
}
