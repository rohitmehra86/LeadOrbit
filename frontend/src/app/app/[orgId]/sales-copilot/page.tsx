"use client";

import { FormEvent, useEffect, useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Lead } from "@/lib/types";
import { ErrorBanner, PageHeader } from "@/components/ui";

export default function SalesCopilotPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [leads, setLeads] = useState<Lead[]>([]);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<{
    advice?: Record<string, unknown>;
    source?: string;
    note?: string;
  } | null>(null);

  useEffect(() => {
    if (!token) return;
    api<{ items: Lead[] }>(`/api/v1/orgs/${orgId}/leads`, { token })
      .then((r) => setLeads(r.items || []))
      .catch(() => setLeads([]));
  }, [orgId, token]);

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    const fd = new FormData(e.currentTarget);
    try {
      const res = await api<NonNullable<typeof result>>(`/api/v1/orgs/${orgId}/ai/sales-copilot`, {
        method: "POST",
        token,
        body: {
          leadId: String(fd.get("leadId") || ""),
          budget_label: String(fd.get("budget") || ""),
          preferred_location: String(fd.get("location") || ""),
          requirements: String(fd.get("requirements") || ""),
        },
      });
      setResult(res);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Sales copilot failed");
    } finally {
      setBusy(false);
    }
  }

  const advice = result?.advice || {};

  return (
    <div>
      <PageHeader
        title="AI Sales Copilot"
        subtitle="Next-best actions from recorded lead data only — never invents conversations. Approve before sending messages."
      />
      {error ? <ErrorBanner message={error} /> : null}
      <form onSubmit={onSubmit} className="panel grid gap-3 p-5 md:grid-cols-2">
        <div className="md:col-span-2">
          <label className="label">Lead</label>
          <select className="field" name="leadId">
            <option value="">Manual context only</option>
            {leads.map((l) => (
              <option key={l.id} value={l.id}>
                {l.fullName || l.email || l.phone || l.id} ({l.stage || "new"})
              </option>
            ))}
          </select>
        </div>
        <div>
          <label className="label">Stated budget</label>
          <input className="field" name="budget" placeholder="₹80 lakh" />
        </div>
        <div>
          <label className="label">Preferred location</label>
          <input className="field" name="location" placeholder="Rajpura" />
        </div>
        <div className="md:col-span-2">
          <label className="label">Requirements</label>
          <textarea className="field min-h-[88px]" name="requirements" placeholder="3 BHK, ready to move" />
        </div>
        <button className="btn-signal md:col-span-2 md:w-fit" disabled={busy}>
          {busy ? "Analyzing…" : "Analyze lead"}
        </button>
      </form>
      {result ? (
        <div className="panel mt-6 space-y-3 p-5">
          <p className="text-sm text-ink-mute">
            Source: {result.source} · {result.note}
          </p>
          {Object.entries(advice).map(([k, v]) => (
            <div key={k}>
              <h3 className="label">{k}</h3>
              {Array.isArray(v) ? (
                <ul className="list-disc pl-5 text-sm">
                  {v.map((x, i) => (
                    <li key={i}>{String(x)}</li>
                  ))}
                </ul>
              ) : (
                <p className="text-sm">{String(v)}</p>
              )}
            </div>
          ))}
        </div>
      ) : null}
    </div>
  );
}
