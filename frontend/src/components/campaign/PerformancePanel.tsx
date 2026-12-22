"use client";

import { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import {
  AlertTriangle,
  ArrowRight,
  CheckCircle2,
  ExternalLink,
  Info,
  RefreshCw,
  TrendingDown,
  TrendingUp,
  Minus,
  XCircle,
} from "lucide-react";
import { api, ApiError } from "@/lib/api";
import {
  type HealthAction,
  type HealthTip,
  type Performance,
  type QuickAction,
  bestDesign,
  compactCount,
  costPerResult,
  daysLeft,
  daysOfFunds,
  formatAmount,
  funnel,
  healthTips,
  platformName,
  platformSummary,
  quickActions,
  results,
  trend,
  verdict,
} from "@/lib/campaignHealth";

const TONE = {
  good: { box: "border-emerald-200 bg-emerald-50 text-emerald-950", Icon: CheckCircle2 },
  info: { box: "border-slate-line bg-electric-mist text-ink", Icon: Info },
  warn: { box: "border-amber-300 bg-amber-50 text-amber-950", Icon: AlertTriangle },
  bad: { box: "border-red-300 bg-red-50 text-red-950", Icon: XCircle },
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

/** How many suggestions show before "Show more". */
const TOP_TIPS = 3;

function Num({ label, value, sub }: { label: string; value: string; sub?: string }) {
  return (
    <div className="rounded-xl border border-ink/10 bg-white p-3">
      <p className="text-xs font-semibold uppercase tracking-wide text-slate-mute">{label}</p>
      <p className="mt-0.5 text-lg font-semibold text-ink">{value}</p>
      {sub ? <p className="mt-0.5 text-xs text-slate-mute">{sub}</p> : null}
    </div>
  );
}

/**
 * "How is my ad doing?" for a non-technical dealer, in this order:
 * 1. one sentence: is it working? 2. what's happening (saw → tapped → enquired) 3. what to do
 * now (top suggestions, one-tap fixes) 4. money (spent, budget and balance left) 5. where leads
 * come from (Facebook / Instagram, best design) and the trend 6. every number, folded away.
 * Before go-live (paused, nothing spent) it is only a money check.
 */
export function PerformancePanel({
  orgId,
  token,
  metaCampaignId,
  active,
  refreshKey = 0,
  onChanged,
}: {
  orgId: string;
  token: string;
  metaCampaignId: string;
  /** The campaign is switched on. */
  active: boolean;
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

  const load = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      setP(await api<Performance>(`/api/v1/orgs/${orgId}/campaigns/${encodeURIComponent(metaCampaignId)}/performance`, { token }));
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
  const spent = t?.spend ?? 0;
  const n = results(p.leads, t);
  const cpl = costPerResult(spent, n);
  const preLaunch = !active && spent === 0;
  const v = verdict(p, active);
  const V = TONE[v.tone];
  const steps = funnel(p);
  const quick = quickActions(p, active);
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
    // A one-tap button already covers these.
    ...healthTips(p, active).filter(
      (tip) =>
        !(tip.id === "ending" && quick.some((q) => q.kind === "extend")) &&
        !(tip.id === "cpl-good" && quick.some((q) => q.kind === "budget")),
    ),
  ].sort((x, y) => ({ bad: 0, warn: 1, good: 2, info: 3 })[x.tone] - ({ bad: 0, warn: 1, good: 2, info: 3 })[y.tone]);
  const shownTips = moreTips ? tips : tips.slice(0, TOP_TIPS);
  const tr = trend(p);
  const where = platformSummary(p);
  const best = bestDesign(p);
  const left = daysLeft(b?.endTime);
  const fundDays = daysOfFunds(a, b);

  function act(action: HealthAction) {
    if (action === "billing" && a?.billingUrl) window.open(a.billingUrl, "_blank", "noopener");
    else if (action === "leads") window.location.assign(`/app/${orgId}/leads`);
    else if (action === "comments") document.getElementById("comments-title")?.scrollIntoView({ behavior: "smooth" });
    else document.getElementById("edit-ad")?.scrollIntoView({ behavior: "smooth" });
  }

  const TrendIcon = tr?.direction === "better" ? TrendingUp : tr?.direction === "worse" ? TrendingDown : Minus;

  return (
    <section className="panel space-y-5 p-4 sm:p-5" aria-labelledby="perf-title">
      <div className="flex flex-wrap items-start justify-between gap-2">
        <h2 id="perf-title" className="section-title">
          {preLaunch ? "Money check before you go live" : "How your ad is doing"}
          {p.demo ? <span className="ml-2 text-sm font-normal text-slate-mute">(demo numbers)</span> : null}
        </h2>
        <button type="button" className="btn-ghost" disabled={loading} onClick={() => void load()}>
          <RefreshCw size={15} className={loading ? "animate-spin" : ""} /> Refresh
        </button>
      </div>

      {/* 1. Is it working? */}
      <div className={`flex items-start gap-3 rounded-2xl border px-4 py-3.5 ${V.box}`}>
        <V.Icon size={24} className="mt-0.5 shrink-0" aria-hidden />
        <div>
          <p className="text-lg font-semibold leading-snug">{v.title}</p>
          <p className="mt-0.5 text-sm">{v.detail}</p>
        </div>
      </div>

      {error ? <p className="text-sm text-danger">{error}</p> : null}
      {done ? <p className="rounded-lg bg-emerald-50 px-3 py-2 text-sm text-emerald-900">✓ {done}</p> : null}
      {p.warnings.map((w) => (
        <p key={w} className="rounded-lg bg-amber-50 px-3 py-2 text-sm text-amber-950">
          {w}
        </p>
      ))}

      {/* 2. What's happening */}
      {preLaunch ? null : (
        <div>
          <p className="mb-2 text-sm font-semibold text-ink">What&apos;s happening</p>
          <ol className="grid gap-2 sm:grid-cols-3">
            {steps.map((s, i) => (
              <li key={s.label} className="relative rounded-xl border border-ink/10 bg-white p-3">
                <p className="text-2xl font-semibold text-ink">{compactCount(s.value)}</p>
                <p className="text-sm text-ink">{s.label}</p>
                {s.hint ? <p className="mt-0.5 text-xs text-slate-mute">{s.hint}</p> : null}
                {i < steps.length - 1 ? (
                  <ArrowRight size={16} className="absolute -right-3 top-1/2 hidden -translate-y-1/2 text-slate-mute sm:block" aria-hidden />
                ) : null}
              </li>
            ))}
          </ol>
          <p className="mt-2 text-sm text-slate-mute">
            {cpl != null ? (
              <>
                Each lead cost you <b className="text-ink">{money(cpl)}</b> (money spent ÷ leads).{" "}
              </>
            ) : null}
            {n > 0 ? (
              <Link href={`/app/${orgId}/leads`} className="font-semibold text-electric underline">
                See who they are →
              </Link>
            ) : null}
          </p>
        </div>
      )}

      {/* 3. What to do now */}
      {tips.length || quick.length ? (
        <div className="space-y-2">
          <p className="text-sm font-semibold text-ink">{preLaunch ? "Before going live" : "What you can do now"}</p>
          {quick.length ? (
            <div className="flex flex-wrap gap-2">
              {quick.map((q) => (
                <button key={q.kind} type="button" className="btn-signal" disabled={!!applying} onClick={() => void apply(q)}>
                  {applying === q.kind ? "Saving…" : q.label}
                </button>
              ))}
            </div>
          ) : null}
          <ul className="space-y-2">
            {shownTips.map((tip) => {
              const s = TONE[tip.tone];
              return (
                <li key={tip.id} className={`flex items-start gap-2 rounded-xl border px-3 py-2.5 text-sm ${s.box}`}>
                  <s.Icon size={18} className="mt-0.5 shrink-0" aria-hidden />
                  <div className="min-w-0 flex-1">
                    <p className="font-semibold">{tip.title}</p>
                    <p className="mt-0.5">{tip.body}</p>
                  </div>
                  {tip.action && (tip.action !== "billing" || a?.billingUrl) ? (
                    <button type="button" className="shrink-0 text-sm font-semibold underline" onClick={() => act(tip.action!)}>
                      {ACTION_LABEL[tip.action]}
                    </button>
                  ) : null}
                </li>
              );
            })}
          </ul>
          {tips.length > TOP_TIPS ? (
            <button type="button" className="text-sm font-semibold text-electric" onClick={() => setMoreTips((x) => !x)}>
              {moreTips ? "Show fewer" : `Show ${tips.length - TOP_TIPS} more suggestion${tips.length - TOP_TIPS === 1 ? "" : "s"}`}
            </button>
          ) : null}
        </div>
      ) : preLaunch && a?.status === "ok" ? (
        <p className="flex items-center gap-2 text-sm text-emerald-800">
          <CheckCircle2 size={16} aria-hidden /> Payments look fine. You can go live.
        </p>
      ) : null}

      {/* 4. Money */}
      <div className="rounded-xl border border-ink/10 p-3 text-sm">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <p className="font-semibold text-ink">Money</p>
          {a?.billingUrl ? (
            <a className="inline-flex items-center gap-1 font-semibold text-electric" href={a.billingUrl} target="_blank" rel="noopener noreferrer">
              <ExternalLink size={14} /> Meta billing
            </a>
          ) : null}
        </div>
        <dl className="mt-2 grid grid-cols-1 gap-x-6 gap-y-1.5 sm:grid-cols-2">
          {preLaunch ? null : (
            <>
              <div className="flex justify-between gap-2">
                <dt className="text-slate-mute">Spent so far</dt>
                <dd className="font-semibold text-ink">
                  {money(spent)} <span className="font-normal text-slate-mute">· {money(p.today?.spend ?? 0)} today</span>
                </dd>
              </div>
              {b?.remaining != null ? (
                <div className="flex justify-between gap-2">
                  <dt className="text-slate-mute">{b.type === "daily" ? "Left of today's budget" : "Budget left"}</dt>
                  <dd className="font-semibold text-ink">
                    {money(b.remaining)} <span className="font-normal text-slate-mute">of {money(b.amount)}</span>
                  </dd>
                </div>
              ) : null}
              <div className="flex justify-between gap-2">
                <dt className="text-slate-mute">Ends</dt>
                <dd className="font-semibold text-ink">
                  {b?.endTime ? `${new Date(b.endTime).toLocaleDateString("en-IN", { day: "numeric", month: "short" })} · ${left} day${left === 1 ? "" : "s"} left` : "When you stop it"}
                </dd>
              </div>
            </>
          )}
          {a ? (
            <>
              <div className="flex justify-between gap-2">
                <dt className="text-slate-mute">Ad account</dt>
                <dd className={a.status === "ok" ? "font-semibold text-emerald-700" : "font-semibold text-danger"}>{a.statusText}</dd>
              </div>
              {a.available != null ? (
                <div className="flex justify-between gap-2">
                  <dt className="text-slate-mute">Prepaid balance left</dt>
                  <dd className="font-semibold text-ink">
                    {money(a.available)}
                    {fundDays != null ? <span className="font-normal text-slate-mute"> · about {fundDays} day{fundDays === 1 ? "" : "s"}</span> : null}
                  </dd>
                </div>
              ) : (
                <div className="flex justify-between gap-2">
                  <dt className="text-slate-mute">Pays with</dt>
                  <dd className="font-semibold text-ink">{a.funding || "No payment method"}</dd>
                </div>
              )}
              {a.balanceDue > 0 ? (
                <div className="flex justify-between gap-2">
                  <dt className="text-slate-mute">Bill due to Meta</dt>
                  <dd className="font-semibold text-ink">{money(a.balanceDue)}</dd>
                </div>
              ) : null}
              {a.spendCapLeft != null ? (
                <div className="flex justify-between gap-2">
                  <dt className="text-slate-mute">Account spending limit left</dt>
                  <dd className="font-semibold text-ink">{money(a.spendCapLeft)}</dd>
                </div>
              ) : null}
            </>
          ) : null}
        </dl>
      </div>

      {/* 5. Where leads come from, and the trend */}
      {!preLaunch && (where || best || tr) ? (
        <div className="space-y-3">
          <p className="text-sm font-semibold text-ink">Where your leads come from</p>
          {tr ? (
            <p className="flex items-center gap-2 text-sm text-ink">
              <TrendIcon size={18} className={tr.direction === "better" ? "text-emerald-700" : tr.direction === "worse" ? "text-amber-700" : "text-slate-mute"} aria-hidden />
              {tr.text}
            </p>
          ) : null}
          {where ? (
            <div className="text-sm">
              <p className="text-ink">{where}</p>
              <div className="mt-1.5 flex flex-wrap gap-2">
                {(p.platforms || []).filter((r) => r.impressions > 0).map((r) => (
                  <span key={r.platform} className="rounded-full border border-ink/10 px-3 py-1 text-xs text-slate-mute">
                    <b className="text-ink">{platformName(r.platform)}</b>: {r.metaLeads + r.chats} leads · {compactCount(r.reach)} people · {money(r.spend)}
                  </span>
                ))}
              </div>
            </div>
          ) : null}
          {best ? (
            <div className="text-sm">
              <p className="text-ink">
                Your designs: Meta shows the one that works best more often.
                {best.metaLeads + best.chats > 0 ? " The winner is marked." : ""}
              </p>
              <div className="mt-2 flex flex-wrap gap-3">
                {(p.designs || []).map((d, i) => {
                  const win = d.adId === best.adId && best.metaLeads + best.chats > 0;
                  return (
                    <div key={d.adId} className={`w-[132px] rounded-xl border p-2 ${win ? "border-signal-dim ring-2 ring-signal/40" : "border-ink/10"}`}>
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
        </div>
      ) : null}

      {/* 6. Every number */}
      {preLaunch ? null : (
        <details className="text-sm">
          <summary className="cursor-pointer select-none font-semibold text-ink">All numbers</summary>
          <div className="mt-3 grid grid-cols-2 gap-3 md:grid-cols-4">
            <Num label="Views" value={compactCount(t?.impressions ?? 0)} sub="times the ad was on a screen" />
            <Num label="People" value={compactCount(t?.reach ?? 0)} sub={t?.frequency ? `each saw it ${t.frequency.toFixed(1)}×` : "different people"} />
            <Num label="Taps" value={compactCount(t?.clicks ?? 0)} sub={t?.ctr ? `${t.ctr.toFixed(2)}% of views` : "taps on the ad"} />
            <Num label="Leads" value={String(n)} sub={t?.chats ? `incl. ${t.chats} WhatsApp chats` : "forms + chats"} />
            <Num label="Cost per lead" value={cpl != null ? money(cpl) : "—"} />
            <Num label="Cost per 1,000 views" value={t?.cpm ? money(t.cpm) : "—"} />
            <Num label="Spent" value={money(spent)} sub={`${money(p.today?.spend ?? 0)} today`} />
            <Num label="Leads today" value={String(results(0, p.today))} />
          </div>
          {p.days.length ? (
            <div className="mt-4 overflow-x-auto">
              <p className="mb-1 font-semibold text-ink">Last 7 days</p>
              <table className="w-full min-w-[420px] text-left">
                <thead className="text-xs uppercase tracking-wide text-slate-mute">
                  <tr>
                    <th className="py-1 pr-3 font-semibold">Day</th>
                    <th className="py-1 pr-3 text-right font-semibold">Spent</th>
                    <th className="py-1 pr-3 text-right font-semibold">Views</th>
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
                      <td className="py-1.5 pr-3 text-right tabular-nums">{money(d.spend)}</td>
                      <td className="py-1.5 pr-3 text-right tabular-nums">{compactCount(d.impressions)}</td>
                      <td className="py-1.5 pr-3 text-right tabular-nums">{d.clicks}</td>
                      <td className="py-1.5 text-right tabular-nums">{d.metaLeads + d.chats}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
              <p className="mt-1 text-xs text-slate-mute">Daily leads are Meta&apos;s count; your lead list in LeadOrbit is the full record.</p>
            </div>
          ) : null}
        </details>
      )}
    </section>
  );
}
