"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Campaign, DraftSummary } from "@/lib/types";
import { visibleDrafts } from "@/lib/drafts";
import {
  ConfirmDialog,
  EmptyState,
  ErrorBanner,
  LoadingBlock,
  PageHeader,
  ToastStack,
} from "@/components/ui";

export default function CampaignsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [items, setItems] = useState<Campaign[] | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [activateId, setActivateId] = useState("");
  const [drafts, setDrafts] = useState<DraftSummary[]>([]);
  const [toasts, setToasts] = useState<
    Array<{ id: string; message: string; tone?: "ok" | "error" | "info" }>
  >([]);

  function toast(message: string, tone: "ok" | "error" | "info" = "ok") {
    const id = String(Date.now());
    setToasts((t) => [...t, { id, message, tone }]);
    setTimeout(() => setToasts((t) => t.filter((x) => x.id !== id)), 4000);
  }

  async function load() {
    if (!token) return;
    const r = await api<{ items: Campaign[] }>(`/api/v1/orgs/${orgId}/campaigns`, { token });
    setItems(r.items);
  }

  async function loadDrafts() {
    if (!token) return;
    try {
      const r = await api<{ items: DraftSummary[] }>(`/api/v1/orgs/${orgId}/campaign-drafts`, { token });
      setDrafts(visibleDrafts(r.items));
    } catch {
      /* drafts are optional on this page */
    }
  }

  useEffect(() => {
    load().catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load campaigns"));
    void loadDrafts();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, token]);

  async function setStatus(metaCampaignId: string, status: "ACTIVE" | "PAUSED", confirm = false) {
    if (!token) return;
    setBusy(true);
    setError("");
    try {
      await api(`/api/v1/orgs/${orgId}/meta/campaigns/${metaCampaignId}/status`, {
        method: "POST",
        token,
        body: { status, confirmActivate: confirm },
      });
      toast(status === "ACTIVE" ? "Campaign activated on Meta" : "Campaign paused on Meta");
      setActivateId("");
      await load();
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Status update failed");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div>
      <PageHeader
        title="Campaign management"
        subtitle="New Meta campaigns stay PAUSED until you explicitly activate them. Meta bills the connected ad account."
        actions={
          <Link className="btn-signal" href={`/app/${orgId}/wizard?new=1`}>
            + New campaign
          </Link>
        }
      />
      {error ? <ErrorBanner message={error} /> : null}
      {drafts.length > 0 ? (
        <Link
          href={`/app/${orgId}/wizard`}
          className="panel mb-6 flex items-center justify-between gap-3 px-4 py-3 transition hover:border-signal/50"
        >
          <span className="font-semibold">
            {drafts.length} draft{drafts.length === 1 ? "" : "s"} in progress
          </span>
          <span className="text-sm font-semibold text-signal-dim">View drafts →</span>
        </Link>
      ) : null}
      {items === null ? (
        <LoadingBlock />
      ) : items.length === 0 ? (
        <EmptyState
          title="No campaigns"
          body="Use the Campaign Wizard to answer a few questions and create a PAUSED Meta launch."
          action={
            <Link className="btn-signal" href={`/app/${orgId}/wizard`}>
              Open Campaign Wizard
            </Link>
          }
        />
      ) : (
        <div className="panel overflow-x-auto">
          <table className="table-dense">
            <thead>
              <tr>
                <th>Name</th>
                <th>Geo</th>
                <th>Budget</th>
                <th>Status</th>
                <th>Meta IDs</th>
                <th>Actions</th>
              </tr>
            </thead>
            <tbody>
              {items.map((c) => (
                <tr key={c.id} className="border-b border-ink/5">
                  <td className="px-4 py-3 font-medium">
                    {c.metaCampaignId ? (
                      <Link
                        className="text-ink hover:text-electric hover:underline"
                        href={`/app/${orgId}/campaigns/${encodeURIComponent(c.metaCampaignId)}`}
                      >
                        {c.name}
                      </Link>
                    ) : (
                      c.name
                    )}
                  </td>
                  <td className="px-4 py-3">{c.geo}</td>
                  <td className="px-4 py-3">
                    {c.budgetAmount} {c.currency}
                  </td>
                  <td className="px-4 py-3">{c.status}</td>
                  <td className="px-4 py-3 text-xs text-ink-mute">
                    {c.metaCampaignId || "—"}
                    {c.landingPageUrl ? (
                      <>
                        <br />
                        <a
                          className="text-signal-dim underline"
                          href={c.landingPageUrl}
                          target="_blank"
                          rel="noreferrer"
                        >
                          Landing
                        </a>
                      </>
                    ) : null}
                  </td>
                  <td className="px-4 py-3">
                    {c.metaCampaignId && !String(c.metaCampaignId).startsWith("demo_") ? (
                      <div className="flex flex-wrap gap-1">
                        <Link
                          className="btn-signal px-2 py-1 text-xs"
                          href={`/app/${orgId}/campaigns/${encodeURIComponent(c.metaCampaignId)}`}
                        >
                          View &amp; edit
                        </Link>
                        <button
                          type="button"
                          className="btn-ghost px-2 py-1 text-xs"
                          disabled={busy}
                          onClick={() => setActivateId(c.metaCampaignId!)}
                        >
                          Activate
                        </button>
                        <button
                          type="button"
                          className="btn-ghost px-2 py-1 text-xs"
                          disabled={busy}
                          onClick={() => void setStatus(c.metaCampaignId!, "PAUSED")}
                        >
                          Pause
                        </button>
                      </div>
                    ) : c.metaCampaignId ? (
                      <Link
                        className="btn-ghost px-2 py-1 text-xs"
                        href={`/app/${orgId}/campaigns/${encodeURIComponent(c.metaCampaignId)}`}
                      >
                        View &amp; edit (demo)
                      </Link>
                    ) : (
                      <span className="text-xs text-slate-mute">Demo / local only</span>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      <ConfirmDialog
        open={!!activateId}
        title="Activate Meta campaign?"
        body="This sets the Meta campaign status to ACTIVE and may start spending on the connected ad account. Confirm only after creative and targeting review."
        confirmLabel="Activate campaign"
        busy={busy}
        onCancel={() => setActivateId("")}
        onConfirm={() => void setStatus(activateId, "ACTIVE", true)}
      />
      <ToastStack items={toasts} onDismiss={(id) => setToasts((t) => t.filter((x) => x.id !== id))} />
    </div>
  );
}
