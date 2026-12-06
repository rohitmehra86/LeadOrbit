"use client";

import { useEffect, useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Dashboard } from "@/lib/types";
import { ErrorBanner, LoadingBlock, PageHeader, Stat } from "@/components/ui";

export default function ReportsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [data, setData] = useState<Dashboard | null>(null);
  const [analytics, setAnalytics] = useState<Record<string, unknown> | null>(null);
  const [error, setError] = useState("");

  useEffect(() => {
    if (!token) return;
    api<Dashboard>(`/api/v1/orgs/${orgId}/dashboard`, { token })
      .then(setData)
      .catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load reports"));
    api<Record<string, unknown>>(`/api/v1/orgs/${orgId}/marketing-analytics`, { token })
      .then(setAnalytics)
      .catch(() => setAnalytics(null));
  }, [orgId, token]);

  if (error) return <ErrorBanner message={error} />;
  if (!data) return <LoadingBlock />;

  const won = data.pipeline.won || 0;
  const lost = data.pipeline.lost || 0;
  const closed = won + lost;
  const winRate = closed > 0 ? `${Math.round((won / closed) * 100)}%` : "n/a";
  const roi = (analytics?.roi || {}) as { available?: boolean; reason?: string };
  const byAgent = Array.isArray(analytics?.byAgent)
    ? (analytics?.byAgent as Array<Record<string, unknown>>)
    : [];
  const byProperty = Array.isArray(analytics?.byProperty)
    ? (analytics?.byProperty as Array<Record<string, unknown>>)
    : [];
  const recommendations = Array.isArray(analytics?.recommendations)
    ? (analytics?.recommendations as Array<Record<string, unknown>>)
    : [];

  return (
    <div>
      <PageHeader
        title="Reports and analytics"
        subtitle="CRM counts are observed. Advertising spend/CTR appear only when Meta returns them — never fabricated."
      />
      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <Stat label="Leads generated" value={data.leadCount} />
        <Stat label="Campaigns launched" value={data.campaignCount} />
        <Stat label="Won deals" value={won} />
        <Stat
          label="Win rate (closed only)"
          value={winRate}
          hint={closed === 0 ? "No closed leads yet" : undefined}
        />
      </div>

      <div className="mt-6 grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        {(
          [
            ["spendTotal", "Spend"],
            ["impressionsTotal", "Impressions"],
            ["clicksTotal", "Clicks"],
            ["leadsTotal", "Attributed leads"],
          ] as const
        ).map(([key, label]) => (
          <Stat
            key={key}
            label={label}
            value={analytics?.[key] == null ? "Unavailable" : String(analytics[key])}
            hint={analytics?.[key] == null ? "Waiting on Meta insights" : undefined}
          />
        ))}
      </div>

      <div className="panel mt-6 p-5 text-sm">
        <p className="font-semibold text-ink">ROI</p>
        <p className="mt-2 text-ink-mute">
          {roi.available
            ? "Revenue attribution available"
            : roi.reason || "Revenue attribution not configured — ROI unavailable"}
        </p>
      </div>

      {byProperty.length ? (
        <div className="panel mt-6 overflow-x-auto p-5">
          <p className="mb-3 font-semibold">Property performance</p>
          <table className="table-dense w-full text-sm">
            <thead>
              <tr>
                <th>Property</th>
                <th>Leads</th>
                <th>Spend</th>
                <th>Clicks</th>
              </tr>
            </thead>
            <tbody>
              {byProperty.map((row) => (
                <tr key={String(row.propertyId)}>
                  <td>{String(row.propertyId)}</td>
                  <td>{String(row.leads ?? "—")}</td>
                  <td>{row.spend == null ? "Unavailable" : String(row.spend)}</td>
                  <td>{row.clicks == null ? "Unavailable" : String(row.clicks)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : null}

      {byAgent.length ? (
        <div className="panel mt-6 overflow-x-auto p-5">
          <p className="mb-3 font-semibold">Agent conversion</p>
          <table className="table-dense w-full text-sm">
            <thead>
              <tr>
                <th>Agent</th>
                <th>Leads</th>
                <th>Won</th>
                <th>Conversion</th>
              </tr>
            </thead>
            <tbody>
              {byAgent.map((row) => (
                <tr key={String(row.agentUserId)}>
                  <td>{String(row.agentUserId)}</td>
                  <td>{String(row.leads ?? 0)}</td>
                  <td>{String(row.won ?? 0)}</td>
                  <td>
                    {row.conversionRate == null
                      ? "—"
                      : `${Math.round(Number(row.conversionRate) * 100)}%`}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : null}

      {recommendations.length ? (
        <ul className="mt-6 space-y-2">
          {recommendations.map((r, i) => (
            <li key={i} className="panel p-4 text-sm">
              <p className="font-medium">{String(r.recommendation || "")}</p>
              <p className="mt-1 text-xs text-slate-mute">
                Evidence: {String(r.evidence || "—")} · Assumption: {String(r.assumption || "—")}
              </p>
            </li>
          ))}
        </ul>
      ) : null}
    </div>
  );
}
