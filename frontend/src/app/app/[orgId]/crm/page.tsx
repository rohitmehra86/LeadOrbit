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
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, token]);

  const selected = useMemo(
    () => items?.find((l) => l.id === selectedId) || null,
    [items, selectedId],
  );

  const byStage = useMemo(() => {
    const map: Record<string, Lead[]> = {};
    for (const s of CRM_STAGES) map[s.id] = [];
    for (const l of items || []) {
      const st = l.stage || "new";
      if (!map[st]) map[st] = [];
      map[st].push(l);
    }
    return map;
  }, [items]);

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

  async function moveStage(leadId: string, stage: string) {
    if (!token) return;
    setBusy(true);
    try {
      await api(`/api/v1/orgs/${orgId}/leads/${leadId}`, {
        method: "PUT",
        token,
        body: { stage },
      });
      await load();
      setSelectedId(leadId);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Move failed");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="animate-rise">
      <PageHeader
        title="CRM pipeline"
        subtitle="Kanban by stage. Select a lead to update notes, follow-ups and activity."
      />
      {error ? <ErrorBanner message={error} /> : null}
      {items === null ? (
        <LoadingBlock />
      ) : items.length === 0 ? (
        <EmptyState
          title="Pipeline empty"
          body="Leads appear here after landing-page or Instant Form capture."
        />
      ) : (
        <div className="space-y-4">
          <div className="flex gap-3 overflow-x-auto pb-2">
            {CRM_STAGES.map((s) => (
              <div
                key={s.id}
                className="panel flex w-[240px] shrink-0 flex-col bg-electric-mist/40"
              >
                <div className="flex items-center justify-between border-b border-slate-line px-3 py-2.5">
                  <p className="text-xs font-semibold uppercase tracking-[0.06em] text-slate-mute">
                    {s.label}
                  </p>
                  <span className="rounded-md bg-white px-1.5 py-0.5 text-xs font-semibold text-ink">
                    {byStage[s.id]?.length || 0}
                  </span>
                </div>
                <div className="max-h-[52vh] space-y-2 overflow-y-auto p-2">
                  {(byStage[s.id] || []).map((l) => (
                    <button
                      key={l.id}
                      type="button"
                      onClick={() => setSelectedId(l.id)}
                      className={`w-full rounded-lg border bg-white p-3 text-left shadow-soft transition ${
                        selectedId === l.id
                          ? "border-electric ring-2 ring-electric/20"
                          : "border-slate-line hover:border-electric/40"
                      }`}
                    >
                      <p className="text-sm font-semibold text-ink">{l.fullName || "Unnamed"}</p>
                      <p className="mt-1 truncate text-xs text-slate-mute">
                        {l.phone || l.email || "No contact"}
                      </p>
                      <p className="mt-2 text-[11px] text-slate-mute">{l.source || "—"}</p>
                    </button>
                  ))}
                </div>
              </div>
            ))}
          </div>

          {selected ? (
            <div className="panel grid gap-6 p-5 lg:grid-cols-2">
              <form onSubmit={save} className="space-y-3">
                <div className="flex items-center justify-between gap-2">
                  <h2 className="text-lg font-semibold">{selected.fullName || "Unnamed"}</h2>
                  <StageBadge stage={selected.stage} />
                </div>
                <p className="text-sm text-slate-mute">
                  {selected.phone || "—"} · {selected.email || "—"}
                </p>
                <div>
                  <label className="label">Stage</label>
                  <select className="field" name="stage" defaultValue={selected.stage || "new"} key={selected.id}>
                    {CRM_STAGES.map((s) => (
                      <option key={s.id} value={s.id}>
                        {s.label}
                      </option>
                    ))}
                  </select>
                </div>
                <div className="flex flex-wrap gap-1.5">
                  {CRM_STAGES.map((s) => (
                    <button
                      key={s.id}
                      type="button"
                      className="btn-ghost px-2 py-1 text-xs"
                      disabled={busy || (selected.stage || "new") === s.id}
                      onClick={() => moveStage(selected.id, s.id)}
                    >
                      → {s.label}
                    </button>
                  ))}
                </div>
                <div>
                  <label className="label">Notes</label>
                  <textarea className="field min-h-24" name="notes" defaultValue={selected.notes || ""} key={`n-${selected.id}`} />
                </div>
                <div>
                  <label className="label">Next follow-up</label>
                  <input
                    className="field"
                    type="datetime-local"
                    name="nextFollowUp"
                    defaultValue={selected.nextFollowUp?.slice(0, 16) || ""}
                    key={`f-${selected.id}`}
                  />
                </div>
                <button className="btn-signal" disabled={busy}>
                  {busy ? "Saving…" : "Save lead"}
                </button>
              </form>

              <div>
                <h3 className="section-title mb-3">Activity</h3>
                <form onSubmit={addNote} className="mb-4 flex gap-2">
                  <input className="field" name="body" required placeholder="Add a note…" />
                  <button className="btn-ghost shrink-0" type="submit">
                    Add
                  </button>
                </form>
                <ul className="max-h-72 space-y-2 overflow-y-auto text-sm">
                  {activities.length === 0 ? (
                    <li className="text-slate-mute">No activity yet.</li>
                  ) : (
                    activities.map((a, i) => (
                      <li key={i} className="rounded-lg border border-slate-line bg-electric-mist/40 px-3 py-2">
                        <p className="text-xs font-semibold uppercase tracking-wide text-slate-mute">
                          {a.activityType || a.type || "note"}
                        </p>
                        <p className="mt-1">{a.body || a.note || JSON.stringify(a)}</p>
                      </li>
                    ))
                  )}
                </ul>
              </div>
            </div>
          ) : null}
        </div>
      )}
    </div>
  );
}
