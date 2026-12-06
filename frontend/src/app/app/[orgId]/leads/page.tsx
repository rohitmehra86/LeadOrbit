"use client";

import { useEffect, useMemo, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { Search } from "lucide-react";
import { api, ApiError, apiBase } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Lead } from "@/lib/types";
import { EmptyState, ErrorBanner, LoadingBlock, PageHeader, StageBadge } from "@/components/ui";

export default function LeadsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [items, setItems] = useState<Lead[] | null>(null);
  const [error, setError] = useState("");
  const [q, setQ] = useState("");
  const [stage, setStage] = useState("all");

  useEffect(() => {
    if (!token) return;
    api<{ items: Lead[] }>(`/api/v1/orgs/${orgId}/leads`, { token })
      .then((r) => setItems(r.items))
      .catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load leads"));
  }, [orgId, token]);

  const filtered = useMemo(() => {
    if (!items) return null;
    const query = q.trim().toLowerCase();
    return items.filter((l) => {
      if (stage !== "all" && (l.stage || "new") !== stage) return false;
      if (!query) return true;
      const hay = `${l.fullName || ""} ${l.email || ""} ${l.phone || ""} ${l.source || ""}`.toLowerCase();
      return hay.includes(query);
    });
  }, [items, q, stage]);

  return (
    <div className="animate-rise">
      <PageHeader
        title="Leads"
        subtitle="Call new leads first. Source-attributed website and Instant Form enquiries."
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

      <div className="mb-4 flex flex-col gap-3 sm:flex-row sm:items-center">
        <div className="relative flex-1">
          <Search size={15} className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-slate-mute" />
          <input
            className="field pl-9"
            placeholder="Search name, phone, email, source…"
            value={q}
            onChange={(e) => setQ(e.target.value)}
          />
        </div>
        <select className="field sm:w-48" value={stage} onChange={(e) => setStage(e.target.value)}>
          <option value="all">All stages</option>
          <option value="new">New</option>
          <option value="contacted">Contacted</option>
          <option value="qualified">Qualified</option>
          <option value="site_visit">Site visit</option>
          <option value="negotiation">Negotiation</option>
          <option value="won">Won</option>
          <option value="lost">Lost</option>
        </select>
      </div>

      {filtered === null ? (
        <LoadingBlock />
      ) : filtered.length === 0 ? (
        <EmptyState
          title={items?.length ? "No matches" : "No leads yet"}
          body={
            items?.length
              ? "Try another search or stage filter."
              : "Launch a campaign from the Campaign Wizard, then share the landing page."
          }
          action={
            !items?.length ? (
              <Link className="btn-signal" href={`/app/${orgId}/wizard`}>
                Open Campaign Wizard
              </Link>
            ) : undefined
          }
        />
      ) : (
        <div className="panel overflow-x-auto">
          <table className="table-dense">
            <thead>
              <tr>
                <th>Name</th>
                <th>Contact</th>
                <th>Source</th>
                <th>Stage</th>
                <th>Created</th>
              </tr>
            </thead>
            <tbody>
              {filtered.map((l) => (
                <tr key={l.id} className="hover:bg-electric-mist/50">
                  <td>
                    <Link
                      className="font-medium text-ink hover:text-electric"
                      href={`/app/${orgId}/crm?lead=${l.id}`}
                    >
                      {l.fullName || "Unnamed"}
                    </Link>
                  </td>
                  <td className="text-slate-mute">
                    <div>{l.phone || "—"}</div>
                    <div className="text-xs">{l.email || ""}</div>
                  </td>
                  <td className="text-slate-mute">{l.source || "—"}</td>
                  <td>
                    <StageBadge stage={l.stage} />
                  </td>
                  <td className="whitespace-nowrap text-slate-mute">
                    {l.createdAt ? new Date(l.createdAt).toLocaleString() : "—"}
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
