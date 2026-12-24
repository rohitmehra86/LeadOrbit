"use client";

import { useEffect, useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { EmptyState, ErrorBanner, LoadingBlock, PageHeader } from "@/components/ui";
import { SettingsNav } from "@/components/settings/SettingsNav";

type Row = {
  id: string;
  action: string;
  status: string;
  requesterId: string;
  createdAt: string;
};

export default function ApprovalsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [items, setItems] = useState<Row[] | null>(null);
  const [error, setError] = useState("");

  async function load() {
    if (!token) return;
    const res = await api<{ items: Row[] }>(`/api/v1/orgs/${orgId}/approvals`, { token });
    setItems(res.items);
  }

  useEffect(() => {
    load().catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load approvals"));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, token]);

  async function decide(id: string, decision: string) {
    try {
      await api(`/api/v1/orgs/${orgId}/approvals/${id}`, {
        method: "POST",
        token,
        body: { decision },
      });
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Decision failed");
    }
  }

  return (
    <div>
      <PageHeader
        title="Approvals"
        subtitle="High-risk actions such as lead export can require a second person when the policy is enabled."
      />
      <SettingsNav orgId={orgId} />
      {error ? <ErrorBanner message={error} /> : null}
      {!items ? (
        <LoadingBlock />
      ) : items.length === 0 ? (
        <EmptyState title="No approval requests" body="Requests appear here when a gated action is attempted." />
      ) : (
        <div className="panel divide-y divide-slate-line">
          {items.map((row) => (
            <div key={row.id} className="flex flex-wrap items-center justify-between gap-3 px-5 py-4">
              <div>
                <p className="font-medium">{row.action}</p>
                <p className="text-sm text-slate-mute">
                  {row.status} · {row.createdAt}
                </p>
              </div>
              {row.status === "pending" ? (
                <div className="flex gap-2">
                  <button className="btn-primary" type="button" onClick={() => void decide(row.id, "approved")}>
                    Approve
                  </button>
                  <button className="btn-ghost" type="button" onClick={() => void decide(row.id, "rejected")}>
                    Reject
                  </button>
                </div>
              ) : null}
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
