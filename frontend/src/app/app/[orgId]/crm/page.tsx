"use client";

import { FormEvent, Suspense, useEffect, useMemo, useState } from "react";
import { useParams, useSearchParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Lead } from "@/lib/types";
import { CRM_STAGES } from "@/lib/types";
import { EmptyState, ErrorBanner, LoadingBlock, PageHeader, StageBadge } from "@/components/ui";

export default function CrmPage() {
  return (
    <Suspense fallback={<LoadingBlock label="Loading CRM…" />}>
      <CrmPageInner />
    </Suspense>
  );
}

function CrmPageInner() {
  const { orgId } = useParams<{ orgId: string }>();
  const search = useSearchParams();
  const { token } = useAuth();
  const [items, setItems] = useState<Lead[] | null>(null);
  const [selectedId, setSelectedId] = useState(search.get("lead") || "");
  const [activities, setActivities] = useState<Array<Record<string, string>>>([]);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  async function load() {
    if (!token) return;
    const res = await api<{ items: Lead[] }>(`/api/v1/orgs/${orgId}/crm/pipeline`, { token });
    setItems(res.items);
    if (!selectedId && res.items[0]) setSelectedId(res.items[0].id);
  }

  useEffect(() => {
    load().catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load CRM"));
  }, [orgId, token]);

  const selected = useMemo(
    () => items?.find((l) => l.id === selectedId) || null,
    [items, selectedId],
  );

  useEffect(() => {
    if (!token || !selectedId) return;
    api<{ activities: Array<Record<string, string>> }>(
      `/api/v1/orgs/${orgId}/leads/${selectedId}`,
      { token },
    )
      .then((r) => setActivities(r.activities || []))
      .catch(() => setActivities([]));
  }, [orgId, token, selectedId]);

  async function save(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!selected) return;
    setBusy(true);
    setError("");
    const fd = new FormData(e.currentTarget);
    try {
      await api(`/api/v1/orgs/${orgId}/leads/${selected.id}`, {
        method: "PUT",
        token,
        body: {
          stage: String(fd.get("stage")),
          notes: String(fd.get("notes") || ""),
          nextFollowUp: String(fd.get("nextFollowUp") || "") || null,
          assignedUserId: String(fd.get("assignedUserId") || "") || null,
        },
      });
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Update failed");
    } finally {
      setBusy(false);
    }
  }

  async function addNote(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!selected) return;
    const fd = new FormData(e.currentTarget);
    await api(`/api/v1/orgs/${orgId}/leads/${selected.id}/activities`, {
      method: "POST",
      token,
      body: { activityType: "note", body: String(fd.get("body")) },
    });
    e.currentTarget.reset();
    const detail = await api<{ activities: Array<Record<string, string>> }>(
      `/api/v1/orgs/${orgId}/leads/${selected.id}`,
      { token },
    );
    setActivities(detail.activities || []);
  }

  return (
    <div>
      <PageHeader
        title="CRM pipeline"
        subtitle="Stages: New → Contacted → Qualified → Site Visit → Negotiation → Won / Lost."
      />
      {error ? <ErrorBanner message={error} /> : null}
      {items === null ? (
        <LoadingBlock />
      ) : items.length === 0 ? (
        <EmptyState title="Pipeline empty" body="Leads appear here after landing-page or Instant Form capture." />
      ) : (
        <div className="grid gap-4 lg:grid-cols-[280px_1fr]">
          <div className="panel max-h-[70vh] overflow-y-auto p-3">
            {items.map((l) => (
              <button
                key={l.id}
                type="button"
                onClick={() => setSelectedId(l.id)}
                className={`mb-2 w-full rounded-xl px-3 py-3 text-left ${selectedId === l.id ? "bg-ink text-white" : "hover:bg-mist"}`}
              >
                <p className="font-medium">{l.fullName || "Unnamed"}</p>
                <div className="mt-1"><StageBadge stage={l.stage} /></div>
              </button>
            ))}
          </div>
          {selected ? (
            <div className="space-y-4">
              <form onSubmit={save} className="panel grid gap-3 p-5 md:grid-cols-2">
                <div className="md:col-span-2">
                  <h2 className="font-display text-2xl font-semibold">{selected.fullName}</h2>
                  <p className="text-sm text-ink-mute">{selected.email} · {selected.phone}</p>
                </div>
                <div>
                  <label className="label">Stage</label>
                  <select className="field" name="stage" defaultValue={selected.stage || "new"}>
                    {CRM_STAGES.map((s) => (
                      <option key={s.id} value={s.id}>{s.label}</option>
                    ))}
                  </select>
                </div>
                <div>
                  <label className="label">Next follow-up</label>
                  <input className="field" type="datetime-local" name="nextFollowUp" />
                </div>
                <div className="md:col-span-2">
                  <label className="label">Notes</label>
                  <textarea className="field min-h-24" name="notes" defaultValue={selected.notes || ""} />
                </div>
                <button className="btn-primary md:w-fit" disabled={busy}>{busy ? "Saving…" : "Save lead"}</button>
              </form>

              <form onSubmit={addNote} className="panel p-5">
                <label className="label">Add activity</label>
                <textarea className="field min-h-20" name="body" required placeholder="Call notes, site visit schedule…" />
                <button className="btn-ghost mt-3">Add note</button>
                <ul className="mt-4 space-y-2 text-sm">
                  {activities.map((a) => (
                    <li key={a.id} className="rounded-lg bg-mist/60 px-3 py-2">
                      <span className="font-semibold">{a.activityType}</span> — {a.body}
                      <div className="text-xs text-ink-mute">{a.createdAt}</div>
                    </li>
                  ))}
                </ul>
              </form>
            </div>
          ) : null}
        </div>
      )}
    </div>
  );
}
