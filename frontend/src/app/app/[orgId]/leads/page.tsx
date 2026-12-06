"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { api, ApiError, apiBase } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Lead } from "@/lib/types";
import { EmptyState, ErrorBanner, LoadingBlock, PageHeader, StageBadge } from "@/components/ui";

export default function LeadsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [items, setItems] = useState<Lead[] | null>(null);
  const [error, setError] = useState("");

  useEffect(() => {
    if (!token) return;
    api<{ items: Lead[] }>(`/api/v1/orgs/${orgId}/leads`, { token })
      .then((r) => setItems(r.items))
      .catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load leads"));
  }, [orgId, token]);

  return (
    <div>
      <PageHeader
        title="Lead inbox"
        subtitle="Call new leads first. Captured website and Instant Form leads with source attribution."
        actions={
          <div className="flex flex-wrap gap-2">
            <Link className="btn-signal" href={`/app/${orgId}/wizard`}>
              + New campaign
            </Link>
            <a
              className="btn-ghost"
              href={`${apiBase()}/api/v1/orgs/${orgId}/leads.csv`}
              onClick={(e) => {
                e.preventDefault();
                if (!token) return;
                fetch(`${apiBase()}/api/v1/orgs/${orgId}/leads.csv`, {
                  headers: { Authorization: `Bearer ${token}` },
                })
                  .then(async (r) => {
                    const blob = await r.blob();
                    const url = URL.createObjectURL(blob);
                    const a = document.createElement("a");
                    a.href = url;
                    a.download = `leads-${orgId}.csv`;
                    a.click();
                    URL.revokeObjectURL(url);
                  })
                  .catch(() => setError("CSV export failed"));
              }}
            >
              Export CSV
            </a>
          </div>
        }
      />
      {error ? <ErrorBanner message={error} /> : null}
      {items === null ? (
        <LoadingBlock />
      ) : items.length === 0 ? (
        <EmptyState
          title="No leads yet"
          body="Launch a campaign from the Campaign Wizard, then share the landing page or Instant Form."
        />
      ) : (
        <div className="overflow-x-auto panel">
          <table className="min-w-full text-left text-sm">
            <thead className="border-b border-ink/10 text-xs uppercase tracking-wide text-ink-mute">
              <tr>
                <th className="px-4 py-3">Name</th>
                <th className="px-4 py-3">Contact</th>
                <th className="px-4 py-3">Source</th>
                <th className="px-4 py-3">Stage</th>
                <th className="px-4 py-3">Created</th>
              </tr>
            </thead>
            <tbody>
              {items.map((l) => (
                <tr key={l.id} className="border-b border-ink/5">
                  <td className="px-4 py-3">
                    <Link className="font-medium text-signal-dim underline" href={`/app/${orgId}/crm?lead=${l.id}`}>
                      {l.fullName || "Unnamed"}
                    </Link>
                  </td>
                  <td className="px-4 py-3">
                    <div>{l.email}</div>
                    <div className="text-xs text-ink-mute">{l.phone}</div>
                  </td>
                  <td className="px-4 py-3">{l.source}</td>
                  <td className="px-4 py-3"><StageBadge stage={l.stage} /></td>
                  <td className="px-4 py-3 text-xs text-ink-mute">{l.createdAt}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
