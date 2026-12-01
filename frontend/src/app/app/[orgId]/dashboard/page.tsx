"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { useEffect, useState } from "react";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Dashboard } from "@/lib/types";
import { CRM_STAGES } from "@/lib/types";
import { ErrorBanner, LoadingBlock, PageHeader, Stat, StageBadge } from "@/components/ui";

export default function DashboardPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [data, setData] = useState<Dashboard | null>(null);
  const [error, setError] = useState("");

  useEffect(() => {
    if (!token) return;
    api<Dashboard>(`/api/v1/orgs/${orgId}/dashboard`, { token })
      .then(setData)
      .catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load dashboard"));
  }, [orgId, token]);

  if (error) return <ErrorBanner message={error} />;
  if (!data) return <LoadingBlock label="Loading dashboard…" />;

  return (
    <div>
      <PageHeader
        title="Dashboard"
        subtitle="Live counts from your organization — campaigns launched, leads captured, CRM stages."
        actions={
          <>
            <Link href={`/app/${orgId}/marketing`} className="btn-signal">
              Launch campaign
            </Link>
            <Link href={`/app/${orgId}/meta`} className="btn-ghost">
              Meta status
            </Link>
          </>
        }
      />

      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <Stat label="Leads" value={data.leadCount} />
        <Stat label="Campaigns" value={data.campaignCount} />
        <Stat label="Properties" value={data.propertyCount} />
        <Stat
          label="Meta"
          value={data.meta.connected ? "Connected" : "Not connected"}
          hint={data.meta.adAccountId || "Connect an ad account to publish"}
        />
      </div>

      <div className="mt-6 grid gap-4 lg:grid-cols-2">
        <section className="panel p-5">
          <h2 className="font-display text-xl font-semibold">Pipeline</h2>
          <div className="mt-4 grid grid-cols-2 gap-3 sm:grid-cols-4">
            {CRM_STAGES.map((s) => (
              <div key={s.id} className="rounded-xl bg-mist/60 px-3 py-3">
                <p className="text-xs text-ink-mute">{s.label}</p>
                <p className="font-display text-2xl font-bold">{data.pipeline[s.id] || 0}</p>
              </div>
            ))}
          </div>
        </section>

        <section className="panel p-5">
          <div className="flex items-center justify-between">
            <h2 className="font-display text-xl font-semibold">Recent leads</h2>
            <Link href={`/app/${orgId}/leads`} className="text-sm font-semibold text-signal-dim">
              View all
            </Link>
          </div>
          <ul className="mt-4 space-y-3">
            {data.recentLeads.length === 0 ? (
              <li className="text-sm text-ink-mute">No leads yet. Publish a landing page from Launch.</li>
            ) : (
              data.recentLeads.map((l) => (
                <li key={l.id} className="flex items-center justify-between gap-3 border-b border-ink/5 pb-3">
                  <div>
                    <p className="font-medium">{l.fullName || "Unnamed"}</p>
                    <p className="text-xs text-ink-mute">{l.email}</p>
                  </div>
                  <StageBadge stage={l.stage} />
                </li>
              ))
            )}
          </ul>
        </section>
      </div>
    </div>
  );
}
