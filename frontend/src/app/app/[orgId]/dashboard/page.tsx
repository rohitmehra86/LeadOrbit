"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { useEffect, useMemo, useState } from "react";
import {
  Building2,
  Megaphone,
  Target,
  TrendingUp,
  Users,
  Link2,
  ArrowUpRight,
} from "lucide-react";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Dashboard } from "@/lib/types";
import { CRM_STAGES } from "@/lib/types";
import { ErrorBanner, LoadingBlock, Panel, StageBadge, StatusPill } from "@/components/ui";

export default function DashboardPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token, user, organizations } = useAuth();
  const [data, setData] = useState<Dashboard | null>(null);
  const [error, setError] = useState("");

  const orgName = organizations.find((o) => o.orgId === orgId)?.orgName || "Organization";

  useEffect(() => {
    if (!token) return;
    api<Dashboard>(`/api/v1/orgs/${orgId}/dashboard`, { token })
      .then(setData)
      .catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load dashboard"));
  }, [orgId, token]);

  const derived = useMemo(() => {
    if (!data) return null;
    const qualified = data.pipeline.qualified || 0;
    const won = data.pipeline.won || 0;
    const conversion =
      data.leadCount > 0 ? Math.round((won / data.leadCount) * 1000) / 10 : null;
    const maxPipe = Math.max(1, ...CRM_STAGES.map((s) => data.pipeline[s.id] || 0));
    return { qualified, won, conversion, maxPipe };
  }, [data]);

  if (error) return <ErrorBanner message={error} />;
  if (!data || !derived) return <LoadingBlock label="Loading dashboard…" />;

  const firstName = (user?.fullName || "there").split(" ")[0];
  const hour = new Date().getHours();
  const greeting = hour < 12 ? "Good morning" : hour < 18 ? "Good afternoon" : "Good evening";

  return (
    <div className="animate-rise space-y-5">
      <div className="flex flex-col gap-3 lg:flex-row lg:items-end lg:justify-between">
        <div>
          <p className="text-xs font-semibold uppercase tracking-[0.08em] text-slate-mute">
            {orgName}
          </p>
          <h1 className="mt-1 text-2xl font-semibold tracking-tight text-ink md:text-[28px]">
            {greeting}, {firstName}
          </h1>
          <p className="mt-1 text-sm text-slate-mute">
            {data.leadCount} leads · {data.campaignCount} campaigns · {data.propertyCount} properties
            {data.meta.connected ? " · Meta connected" : " · Meta not connected"}
          </p>
        </div>
        <div className="flex flex-wrap gap-2">
          <Link href={`/app/${orgId}/wizard`} className="btn-signal">
            Launch campaign
          </Link>
          <Link href={`/app/${orgId}/meta`} className="btn-ghost">
            <Link2 size={14} /> Integrations
          </Link>
        </div>
      </div>

      <div className="grid grid-cols-2 gap-3 md:grid-cols-3 xl:grid-cols-5 [&>*:last-child]:col-span-2 md:[&>*:last-child]:col-span-1">
        <Kpi icon={<Users size={16} />} label="Total leads" value={data.leadCount} />
        <Kpi icon={<Target size={16} />} label="Qualified" value={derived.qualified} hint="CRM stage" />
        <Kpi
          icon={<TrendingUp size={16} />}
          label="Win rate"
          value={derived.conversion === null ? "—" : `${derived.conversion}%`}
          hint={derived.conversion === null ? "No leads yet" : "Won ÷ total leads"}
        />
        <Kpi icon={<Megaphone size={16} />} label="Campaigns" value={data.campaignCount} />
        <Kpi icon={<Building2 size={16} />} label="Properties" value={data.propertyCount} />
      </div>

      <div className="grid gap-4 xl:grid-cols-[1.4fr_1fr]">
        <Panel
          title="CRM pipeline"
          action={
            <Link href={`/app/${orgId}/crm`} className="text-sm font-semibold text-electric">
              Open CRM
            </Link>
          }
        >
          <div className="space-y-3">
            {CRM_STAGES.map((s) => {
              const n = data.pipeline[s.id] || 0;
              const pct = Math.round((n / derived.maxPipe) * 100);
              return (
                <div key={s.id}>
                  <div className="mb-1 flex items-center justify-between text-sm">
                    <span className="font-medium text-ink">{s.label}</span>
                    <span className="tabular-nums text-slate-mute">{n}</span>
                  </div>
                  <div className="h-2 overflow-hidden rounded-full bg-electric-mist">
                    <div
                      className="h-full rounded-full bg-electric transition-all"
                      style={{ width: `${pct}%` }}
                    />
                  </div>
                </div>
              );
            })}
          </div>
        </Panel>

        <Panel title="AI intelligence">
          <ul className="space-y-3 text-sm">
            {!data.meta.connected ? (
              <Insight
                title="Connect Meta to launch ads"
                body="Integrations → Connect Meta (demo works locally). Required before approve."
                href={`/app/${orgId}/meta`}
              />
            ) : (
              <Insight
                title="Meta is connected"
                body={data.meta.adAccountId || "Ad account linked. Ready for paused launches."}
                href={`/app/${orgId}/meta`}
              />
            )}
            {data.leadCount === 0 ? (
              <Insight
                title="No leads yet"
                body="Run Campaign Wizard to prepare a PAUSED Meta campaign and landing page."
                href={`/app/${orgId}/wizard`}
              />
            ) : (
              <Insight
                title="Work the newest leads first"
                body={`${data.recentLeads.length} recent lead(s) in inbox. Call within 15 minutes for best conversion.`}
                href={`/app/${orgId}/leads`}
              />
            )}
            {data.propertyCount === 0 ? (
              <Insight
                title="Add a property"
                body="Properties feed Creative Studio and campaign briefs."
                href={`/app/${orgId}/properties`}
              />
            ) : (
              <Insight
                title="Generate creatives"
                body="Creative Studio can draft Meta-safe copy from your property details."
                href={`/app/${orgId}/studio`}
              />
            )}
          </ul>
        </Panel>
      </div>

      <div className="grid gap-4 xl:grid-cols-2">
        <Panel
          title="Recent leads"
          action={
            <Link href={`/app/${orgId}/leads`} className="text-sm font-semibold text-electric">
              View all
            </Link>
          }
        >
          {data.recentLeads.length === 0 ? (
            <p className="text-sm text-slate-mute">No leads yet. Launch a campaign to start capturing.</p>
          ) : (
            <div className="overflow-x-auto">
              <table className="table-dense">
                <thead>
                  <tr>
                    <th>Name</th>
                    <th>Source</th>
                    <th>Stage</th>
                  </tr>
                </thead>
                <tbody>
                  {data.recentLeads.map((l) => (
                    <tr key={l.id}>
                      <td>
                        <Link
                          href={`/app/${orgId}/crm?lead=${l.id}`}
                          className="font-medium text-ink hover:text-electric"
                        >
                          {l.fullName || "Unnamed"}
                        </Link>
                        <p className="text-xs text-slate-mute">{l.phone || l.email || "—"}</p>
                      </td>
                      <td className="text-slate-mute">{l.source || "—"}</td>
                      <td>
                        <StageBadge stage={l.stage} />
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </Panel>

        <Panel
          title="Campaigns"
          action={
            <Link href={`/app/${orgId}/campaigns`} className="text-sm font-semibold text-electric">
              Manage
            </Link>
          }
        >
          {data.recentCampaigns.length === 0 ? (
            <p className="text-sm text-slate-mute">No launch plans yet. Use Campaign Wizard to create one.</p>
          ) : (
            <div className="space-y-3">
              <div className="max-h-[320px] overflow-auto">
                <table className="table-dense">
                  <thead>
                    <tr>
                      <th>Campaign</th>
                      <th>Geo</th>
                      <th>Budget</th>
                      <th>Status</th>
                    </tr>
                  </thead>
                  <tbody>
                    {data.recentCampaigns.map((c, idx) => (
                      <tr key={c.id || `${c.name}-${idx}`}>
                        <td className="font-medium">{c.name}</td>
                        <td className="text-slate-mute">{c.geo || "—"}</td>
                        <td className="tabular-nums text-slate-mute">
                          {c.budgetAmount != null
                            ? `${c.currency || "INR"} ${c.budgetAmount}`
                            : "—"}
                        </td>
                        <td>
                          <StatusPill
                            tone={
                              String(c.status || "").includes("pause") ||
                              String(c.status || "").includes("demo")
                                ? "warn"
                                : "info"
                            }
                          >
                            {c.status || "unknown"}
                          </StatusPill>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <p className="text-xs text-slate-mute">
                Showing {data.recentCampaigns.length} of {data.campaignCount} campaign
                {data.campaignCount === 1 ? "" : "s"}
                {data.campaignCount > data.recentCampaigns.length ? " — open Manage for the full list." : "."}
              </p>
            </div>
          )}
        </Panel>
      </div>
    </div>
  );
}

function Kpi({
  icon,
  label,
  value,
  hint,
}: {
  icon: React.ReactNode;
  label: string;
  value: string | number;
  hint?: string;
}) {
  return (
    <div className="kpi-card">
      <div className="mb-3 flex items-center justify-between gap-2">
        <p className="min-w-0 text-[11px] font-semibold uppercase tracking-[0.06em] text-slate-mute sm:text-xs">{label}</p>
        <span className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-electric-soft text-electric">
          {icon}
        </span>
      </div>
      <p className="text-2xl font-semibold tracking-tight text-ink sm:text-[28px]">{value}</p>
      {hint ? <p className="mt-1.5 text-xs text-slate-mute">{hint}</p> : null}
    </div>
  );
}

function Insight({
  title,
  body,
  href,
}: {
  title: string;
  body: string;
  href: string;
}) {
  return (
    <li className="rounded-lg border border-slate-line bg-electric-mist/60 p-3">
      <div className="flex items-start justify-between gap-2">
        <div>
          <p className="font-semibold text-ink">{title}</p>
          <p className="mt-1 text-slate-mute">{body}</p>
        </div>
        <Link href={href} className="shrink-0 text-electric" aria-label={title}>
          <ArrowUpRight size={16} />
        </Link>
      </div>
    </li>
  );
}
