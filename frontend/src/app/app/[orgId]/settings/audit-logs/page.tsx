"use client";

import { useEffect, useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { EmptyState, ErrorBanner, LoadingBlock, PageHeader } from "@/components/ui";
import { SettingsNav } from "@/components/settings/SettingsNav";

type Row = { id: string; userId: string; action: string; detail: string; createdAt: string };

export default function AuditLogsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [items, setItems] = useState<Row[] | null>(null);
  const [error, setError] = useState("");

  useEffect(() => {
    if (!token) return;
    api<{ items: Row[] }>(`/api/v1/orgs/${orgId}/audit-logs`, { token })
      .then((r) => setItems(r.items))
      .catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load audit logs"));
  }, [orgId, token]);

  return (
    <div>
      <PageHeader title="Audit logs" subtitle="Sensitive administration events. Secrets are never written here." />
      <SettingsNav orgId={orgId} />
      {error ? <ErrorBanner message={error} /> : null}
      {!items ? (
        <LoadingBlock />
      ) : items.length === 0 ? (
        <EmptyState title="No events yet" body="Role changes, exports, and sign-in events appear here." />
      ) : (
        <div className="panel overflow-x-auto">
          <table className="min-w-full text-left text-sm">
            <thead className="border-b border-slate-line text-xs uppercase text-slate-mute">
              <tr>
                <th className="px-4 py-3">When</th>
                <th className="px-4 py-3">Action</th>
                <th className="px-4 py-3">Detail</th>
              </tr>
            </thead>
            <tbody>
              {items.map((row) => (
                <tr key={row.id} className="border-b border-slate-line/70">
                  <td className="px-4 py-3">{row.createdAt}</td>
                  <td className="px-4 py-3 font-medium">{row.action}</td>
                  <td className="px-4 py-3">{row.detail}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
