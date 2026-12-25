"use client";

import {
  DragEvent,
  FormEvent,
  Suspense,
  useEffect,
  useMemo,
  useRef,
  useState,
} from "react";
import { useParams, useSearchParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { can, type AccessPayload } from "@/lib/permissions";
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
  const [draggingId, setDraggingId] = useState("");
  const [dropStage, setDropStage] = useState("");
  const [score, setScore] = useState<Record<string, unknown> | null>(null);
  const [scoreBusy, setScoreBusy] = useState(false);
  const [access, setAccess] = useState<AccessPayload | null>(null);
  const [shares, setShares] = useState<Array<{ id: string; userId?: string | null; teamId?: string | null }>>([]);
  const [members, setMembers] = useState<Array<{ id: string; fullName?: string; email?: string }>>([]);
  const [teams, setTeams] = useState<Array<{ id: string; name: string }>>([]);
  const [shareTarget, setShareTarget] = useState("");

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

  useEffect(() => {
    if (!token) return;
    api<AccessPayload>(`/api/v1/orgs/${orgId}/access`, { token })
      .then(setAccess)
      .catch(() => setAccess(null));
  }, [orgId, token]);

  const selected = useMemo(
    () => items?.find((l) => l.id === selectedId) || null,
    [items, selectedId],
  );
  const detailRef = useRef<HTMLDivElement>(null);

  // On phones/tablets the lead detail sits below the board; bring it into view on tap.
  function selectLead(id: string) {
    setSelectedId(id);
    if (typeof window !== "undefined" && window.matchMedia("(max-width: 1279px)").matches) {
      window.setTimeout(() => detailRef.current?.scrollIntoView({ behavior: "smooth", block: "start" }), 50);
    }
  }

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
    setScore(null);
    api<{ activities: Array<Record<string, string>> }>(
      `/api/v1/orgs/${orgId}/leads/${selectedId}`,
      { token },
    )
      .then((r) => setActivities(r.activities || []))
      .catch(() => setActivities([]));
  }, [orgId, token, selectedId]);

  useEffect(() => {
    if (!token || !selectedId || !(can(access, "leads.assign") || can(access, "leads.reassign"))) {
      setShares([]);
      return;
    }
    api<{ items: Array<{ id: string; userId?: string | null; teamId?: string | null }> }>(
      `/api/v1/orgs/${orgId}/leads/${selectedId}/shares`,
      { token },
    )
      .then((r) => setShares(r.items || []))
      .catch(() => setShares([]));
    if (can(access, "users.view")) {
      api<{ items: Array<{ id: string; fullName?: string; email?: string }> }>(
        `/api/v1/orgs/${orgId}/rbac/members`,
        { token },
      )
        .then((r) => setMembers(r.items || []))
        .catch(() => setMembers([]));
    }
    if (can(access, "teams.view")) {
      api<{ items: Array<{ id: string; name: string }> }>(`/api/v1/orgs/${orgId}/teams`, { token })
        .then((r) => setTeams(r.items || []))
        .catch(() => setTeams([]));
    }
  }, [orgId, token, selectedId, access]);

  async function shareSelected(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!selected || !shareTarget) return;
    const [kind, id] = shareTarget.split(":");
    try {
      const res = await api<{ items: Array<{ id: string; userId?: string | null; teamId?: string | null }> }>(
        `/api/v1/orgs/${orgId}/leads/${selected.id}/shares`,
        {
          method: "POST",
          token,
          body: kind === "team" ? { teamId: id } : { userId: id },
        },
      );
      setShares(res.items || []);
      setShareTarget("");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not share lead");
    }
  }

  async function removeShare(shareId: string) {
    if (!selected) return;
    try {
      const res = await api<{ items: Array<{ id: string; userId?: string | null; teamId?: string | null }> }>(
        `/api/v1/orgs/${orgId}/leads/${selected.id}/shares/${shareId}`,
        { method: "DELETE", token },
      );
      setShares(res.items || []);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not remove share");
    }
  }

  async function runScore(useAi: boolean) {
    if (!token || !selectedId) return;
    setScoreBusy(true);
    setError("");
    try {
      const res = await api<Record<string, unknown>>(
        `/api/v1/orgs/${orgId}/leads/${selectedId}/score`,
        { method: "POST", token, body: { useAi } },
      );
      setScore(res);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Scoring failed");
    } finally {
      setScoreBusy(false);
    }
  }

  async function overrideSegment(segment: string) {
    if (!token || !selectedId) return;
    setScoreBusy(true);
    try {
      await api(`/api/v1/orgs/${orgId}/leads/${selectedId}/score/override`, {
        method: "POST",
        token,
        body: { segment, feedback: "Human override from CRM" },
      });
      setScore((prev) => (prev ? { ...prev, humanOverrideSegment: segment } : prev));
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Override failed");
    } finally {
      setScoreBusy(false);
    }
  }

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
    if (!token || !items) return;
    const current = items.find((l) => l.id === leadId);
    if (!current || (current.stage || "new") === stage) return;

    const previous = items;
    setItems(items.map((l) => (l.id === leadId ? { ...l, stage } : l)));
    setSelectedId(leadId);
    setBusy(true);
    setError("");
    try {
      await api(`/api/v1/orgs/${orgId}/leads/${leadId}`, {
        method: "PUT",
        token,
        body: { stage },
      });
      await load();
      const detail = await api<{ activities: Array<Record<string, string>> }>(
        `/api/v1/orgs/${orgId}/leads/${leadId}`,
        { token },
      );
      setActivities(detail.activities || []);
    } catch (err) {
      setItems(previous);
      setError(err instanceof ApiError ? err.message : "Move failed");
    } finally {
      setBusy(false);
    }
  }

  function onCardDragStart(e: DragEvent<HTMLButtonElement>, leadId: string) {
    e.dataTransfer.setData("text/lead-id", leadId);
    e.dataTransfer.setData("text/plain", leadId);
    e.dataTransfer.effectAllowed = "move";
    setDraggingId(leadId);
  }

  function onCardDragEnd() {
    setDraggingId("");
    setDropStage("");
  }

  function onColumnDragOver(e: DragEvent<HTMLDivElement>, stageId: string) {
    e.preventDefault();
    e.dataTransfer.dropEffect = "move";
    if (dropStage !== stageId) setDropStage(stageId);
  }

  function onColumnDragLeave(e: DragEvent<HTMLDivElement>, stageId: string) {
    const related = e.relatedTarget as Node | null;
    if (related && e.currentTarget.contains(related)) return;
    if (dropStage === stageId) setDropStage("");
  }

  function onColumnDrop(e: DragEvent<HTMLDivElement>, stageId: string) {
    e.preventDefault();
    const leadId =
      e.dataTransfer.getData("text/lead-id") || e.dataTransfer.getData("text/plain");
    setDraggingId("");
    setDropStage("");
    if (!leadId) return;
    void moveStage(leadId, stageId);
  }

  return (
    <div className="animate-rise">
      <PageHeader
        title="CRM pipeline"
        subtitle="Drag leads between stages, or use the stage buttons. Select a lead for notes and follow-ups."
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
          <p className="text-sm text-slate-mute">
            Drag a lead card onto another column to change stage. Open stages and closed (Won / Lost) are
            both shown below.
          </p>
          {(
            [
              {
                title: "Open pipeline",
                stages: CRM_STAGES.filter((s) => s.id !== "won" && s.id !== "lost"),
              },
              {
                title: "Closed",
                stages: CRM_STAGES.filter((s) => s.id === "won" || s.id === "lost"),
              },
            ] as const
          ).map((group) => (
            <div key={group.title} className="space-y-2">
              <p className="text-xs font-semibold uppercase tracking-[0.08em] text-slate-mute">
                {group.title}
              </p>
              <div className="-mx-4 flex snap-x snap-mandatory gap-3 overflow-x-auto px-4 pb-2 sm:mx-0 sm:grid sm:grid-cols-2 sm:overflow-visible sm:px-0 sm:pb-0 lg:grid-cols-3 xl:grid-cols-5">
                {group.stages.map((s) => {
                  const isDropTarget = dropStage === s.id;
                  return (
                    <div
                      key={s.id}
                      onDragOver={(e) => onColumnDragOver(e, s.id)}
                      onDragLeave={(e) => onColumnDragLeave(e, s.id)}
                      onDrop={(e) => onColumnDrop(e, s.id)}
                      className={`panel flex min-h-[180px] w-[80%] shrink-0 snap-start flex-col transition sm:w-auto ${
                        isDropTarget
                          ? "border-electric bg-electric/10 ring-2 ring-electric/30"
                          : "bg-electric-mist/40"
                      }`}
                    >
                      <div className="flex items-center justify-between border-b border-slate-line px-3 py-2.5">
                        <p className="text-xs font-semibold uppercase tracking-[0.06em] text-slate-mute">
                          {s.label}
                        </p>
                        <span className="rounded-md bg-white px-1.5 py-0.5 text-xs font-semibold text-ink">
                          {byStage[s.id]?.length || 0}
                        </span>
                      </div>
                      <div className="max-h-[40vh] min-h-[100px] space-y-2 overflow-y-auto p-2">
                        {(byStage[s.id] || []).map((l) => (
                          <button
                            key={l.id}
                            type="button"
                            draggable
                            onDragStart={(e) => onCardDragStart(e, l.id)}
                            onDragEnd={onCardDragEnd}
                            onClick={() => selectLead(l.id)}
                            className={`w-full cursor-grab rounded-lg border bg-white p-3 text-left shadow-soft transition active:cursor-grabbing ${
                              selectedId === l.id
                                ? "border-electric ring-2 ring-electric/20"
                                : "border-slate-line hover:border-electric/40"
                            } ${draggingId === l.id ? "opacity-50" : ""}`}
                          >
                            <p className="text-sm font-semibold text-ink">
                              {l.fullName || "Unnamed"}
                            </p>
                            <p className="mt-1 truncate text-xs text-slate-mute">
                              {l.phone || l.email || "No contact"}
                            </p>
                            <p className="mt-2 text-[11px] text-slate-mute">{l.source || "—"}</p>
                          </button>
                        ))}
                        {(byStage[s.id] || []).length === 0 ? (
                          <p className="px-1 py-6 text-center text-xs text-slate-mute">
                            Drop leads here
                          </p>
                        ) : null}
                      </div>
                    </div>
                  );
                })}
              </div>
            </div>
          ))}

          {selected ? (
            <div ref={detailRef} className="panel grid scroll-mt-20 gap-6 p-4 sm:p-5 lg:grid-cols-2">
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
                  <select
                    className="field"
                    name="stage"
                    value={selected.stage || "new"}
                    key={`${selected.id}-${selected.stage || "new"}`}
                    onChange={(e) => moveStage(selected.id, e.target.value)}
                  >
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
                  <textarea
                    className="field min-h-24"
                    name="notes"
                    defaultValue={selected.notes || ""}
                    key={`n-${selected.id}`}
                  />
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

              {can(access, "leads.assign") || can(access, "leads.reassign") ? (
                <div className="space-y-3 lg:col-span-2">
                  <h3 className="section-title">Share lead</h3>
                  <p className="text-xs text-slate-mute">
                    Sharing makes this lead visible to that person or team, including roles limited to explicitly shared leads.
                  </p>
                  <form onSubmit={shareSelected} className="flex flex-wrap gap-2">
                    <select
                      className="field min-w-[220px]"
                      value={shareTarget}
                      onChange={(e) => setShareTarget(e.target.value)}
                      required
                    >
                      <option value="">Share with a person or team</option>
                      {members.map((m) => (
                        <option key={m.id} value={`user:${m.id}`}>
                          {m.fullName || m.email || m.id}
                        </option>
                      ))}
                      {teams.map((t) => (
                        <option key={t.id} value={`team:${t.id}`}>
                          Team: {t.name}
                        </option>
                      ))}
                    </select>
                    <button className="btn-ghost" type="submit">
                      Share
                    </button>
                  </form>
                  <ul className="space-y-2 text-sm">
                    {shares.length === 0 ? (
                      <li className="text-slate-mute">Not shared with anyone yet.</li>
                    ) : (
                      shares.map((share) => (
                        <li key={share.id} className="flex items-center justify-between gap-2 rounded-lg border border-slate-line px-3 py-2">
                          <span>
                            {share.userId
                              ? members.find((m) => m.id === share.userId)?.fullName ||
                                members.find((m) => m.id === share.userId)?.email ||
                                share.userId
                              : `Team: ${teams.find((t) => t.id === share.teamId)?.name || share.teamId}`}
                          </span>
                          <button className="btn-ghost px-2 py-1 text-xs" type="button" onClick={() => void removeShare(share.id)}>
                            Remove
                          </button>
                        </li>
                      ))
                    )}
                  </ul>
                </div>
              ) : null}

              <div className="space-y-6">
                <div>
                  <h3 className="section-title mb-3">AI lead intelligence</h3>
                  <p className="mb-3 text-xs text-slate-mute">
                    Scores are predictions to assist sales — not observed conversion outcomes.
                  </p>
                  <div className="mb-3 flex flex-wrap gap-2">
                    <button
                      type="button"
                      className="btn-ghost text-xs"
                      disabled={scoreBusy}
                      onClick={() => runScore(false)}
                    >
                      Rule score
                    </button>
                    <button
                      type="button"
                      className="btn-signal text-xs"
                      disabled={scoreBusy}
                      onClick={() => runScore(true)}
                    >
                      {scoreBusy ? "Scoring…" : "Score with AI"}
                    </button>
                  </div>
                  {score ? (
                    <div className="space-y-2 rounded-lg border border-slate-line bg-electric-mist/40 p-3 text-sm">
                      <p>
                        <span className="font-semibold">Score:</span> {String(score.score ?? "—")} ·{" "}
                        <span className="font-semibold">Segment:</span>{" "}
                        {String(score.humanOverrideSegment || score.segment || "—")}
                      </p>
                      <p>
                        <span className="font-semibold">Intent:</span> {String(score.intent ?? "—")}
                      </p>
                      <p>
                        <span className="font-semibold">Conversion probability (prediction):</span>{" "}
                        {score.conversionProbability != null
                          ? `${Math.round(Number(score.conversionProbability) * 100)}%`
                          : "—"}
                      </p>
                      <p>
                        <span className="font-semibold">Next action:</span>{" "}
                        {String(score.nextAction ?? "—")}
                      </p>
                      <p className="whitespace-pre-wrap text-slate-mute">
                        {String(score.followUpSuggestion ?? "")}
                      </p>
                      <p className="text-[11px] italic text-slate-mute">
                        {String(score.disclaimer ?? "")}
                      </p>
                      <div className="flex flex-wrap gap-1.5 pt-1">
                        {(["hot", "warm", "cold"] as const).map((seg) => (
                          <button
                            key={seg}
                            type="button"
                            className="btn-ghost px-2 py-1 text-xs capitalize"
                            disabled={scoreBusy}
                            onClick={() => overrideSegment(seg)}
                          >
                            Override → {seg}
                          </button>
                        ))}
                      </div>
                    </div>
                  ) : null}
                </div>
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
                        <li
                          key={a.id || String(i)}
                          className="rounded-lg border border-slate-line bg-electric-mist/40 px-3 py-2"
                        >
                          <p className="text-xs font-semibold uppercase tracking-wide text-slate-mute">
                            {(() => {
                              const t = String(a.activityType || a.type || "note");
                              const names: Record<string, string> = {
                                note: "Note",
                                stage_change: "Stage changed",
                                assign: "Assigned",
                                meta_feedback: "Sent to Meta",
                              };
                              return names[t] ?? t.replace(/_/g, " ");
                            })()}
                          </p>
                          <p className="mt-1">{a.body || a.note || JSON.stringify(a)}</p>
                        </li>
                      ))
                    )}
                  </ul>
                </div>
              </div>
            </div>
          ) : null}
        </div>
      )}
    </div>
  );
}
