"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Campaign } from "@/lib/types";
import { EmptyState, ErrorBanner, LoadingBlock, PageHeader } from "@/components/ui";

export default function CampaignsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [items, setItems] = useState<Campaign[] | null>(null);
  const [error, setError] = useState("");

  useEffect(() => {
    if (!token) return;
    api<{ items: Campaign[] }>(`/api/v1/orgs/${orgId}/campaigns`, { token })
      .then((r) => setItems(r.items))
      .catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load campaigns"));
  }, [orgId, token]);

  return (
    <div>
      <PageHeader
        title="Campaign management"
        subtitle="Launch plans persisted for this organization. Status reflects Meta create outcome (typically PAUSED)."
        actions={
          <Link className="btn-signal" href={`/app/${orgId}/wizard`}>
            + New campaign
          </Link>
        }
      />
      {error ? <ErrorBanner message={error} /> : null}
      {items === null ? (
        <LoadingBlock />
      ) : items.length === 0 ? (
        <EmptyState
          title="No campaigns"
          body="Use the Campaign Wizard to answer a few questions and create a PAUSED Meta launch."
        />
      ) : (
        <div className="overflow-x-auto panel">
          <table className="min-w-full text-left text-sm">
            <thead className="border-b border-ink/10 text-xs uppercase tracking-wide text-ink-mute">
              <tr>
                <th className="px-4 py-3">Name</th>
                <th className="px-4 py-3">Geo</th>
                <th className="px-4 py-3">Budget</th>
                <th className="px-4 py-3">Status</th>
                <th className="px-4 py-3">Meta IDs</th>
              </tr>
            </thead>
            <tbody>
              {items.map((c) => (
                <tr key={c.id} className="border-b border-ink/5">
                  <td className="px-4 py-3 font-medium">{c.name}</td>
                  <td className="px-4 py-3">{c.geo}</td>
                  <td className="px-4 py-3">{c.budgetAmount} {c.currency}</td>
                  <td className="px-4 py-3">{c.status}</td>
                  <td className="px-4 py-3 text-xs text-ink-mute">
                    {c.metaCampaignId || "—"}
                    {c.landingPageUrl ? (
                      <>
                        <br />
                        <a className="text-signal-dim underline" href={c.landingPageUrl} target="_blank" rel="noreferrer">
                          Landing
                        </a>
                      </>
                    ) : null}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
