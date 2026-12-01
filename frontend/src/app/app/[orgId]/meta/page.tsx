"use client";

import { FormEvent, Suspense, useEffect, useState } from "react";
import { useParams, useSearchParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { MetaPublic } from "@/lib/types";
import { ErrorBanner, LoadingBlock, PageHeader } from "@/components/ui";

type Named = { id: string; name: string };

export default function MetaPage() {
  return (
    <Suspense fallback={<LoadingBlock label="Loading Meta…" />}>
      <MetaPageInner />
    </Suspense>
  );
}

function MetaPageInner() {
  const { orgId } = useParams<{ orgId: string }>();
  const search = useSearchParams();
  const { token } = useAuth();
  const [meta, setMeta] = useState<MetaPublic | null>(null);
  const [error, setError] = useState(search.get("error") || "");
  const [nonce, setNonce] = useState(search.get("nonce") || "");
  const step = search.get("step") || (nonce ? "pick" : "status");
  const [accounts, setAccounts] = useState<Named[]>([]);
  const [pages, setPages] = useState<Named[]>([]);
  const [busy, setBusy] = useState(false);

  async function loadStatus() {
    if (!token) return;
    const res = await api<{ item: { connection: MetaPublic; connected: boolean } }>(
      `/api/v1/orgs/${orgId}/meta/status`,
      { token },
    );
    setMeta(res.item.connection);
  }

  useEffect(() => {
    loadStatus().catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load Meta status"));
  }, [orgId, token]);

  useEffect(() => {
    if (!token || step !== "pick" || !nonce) return;
    api<{ adAccounts: Named[]; pages: Named[] }>(
      `/api/v1/orgs/${orgId}/meta/oauth/assets?nonce=${encodeURIComponent(nonce)}`,
      { token },
    )
      .then((r) => {
        setAccounts(r.adAccounts || []);
        setPages(r.pages || []);
      })
      .catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load Meta assets"));
  }, [orgId, token, step, nonce]);

  async function startOAuth() {
    setBusy(true);
    setError("");
    try {
      const res = await api<{ url: string; detail?: string }>(`/api/v1/orgs/${orgId}/meta/oauth/start`, {
        method: "POST",
        token,
      });
      if (!res.url) {
        setError(res.detail || "Meta app not configured");
        setBusy(false);
        return;
      }
      window.location.href = res.url;
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Could not start OAuth");
      setBusy(false);
    }
  }

  async function complete(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    const fd = new FormData(e.currentTarget);
    try {
      await api(`/api/v1/orgs/${orgId}/meta/oauth/complete`, {
        method: "POST",
        token,
        body: {
          nonce,
          adAccountId: String(fd.get("adAccountId")),
          pageId: String(fd.get("pageId")),
          pixelId: String(fd.get("pixelId") || ""),
          leadGenFormId: String(fd.get("leadGenFormId") || ""),
        },
      });
      setNonce("");
      await loadStatus();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not save connection");
    } finally {
      setBusy(false);
    }
  }

  async function disconnect() {
    setBusy(true);
    try {
      await api(`/api/v1/orgs/${orgId}/meta/oauth/disconnect`, { method: "POST", token });
      await loadStatus();
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Disconnect failed");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div>
      <PageHeader
        title="Meta account connection"
        subtitle="OAuth into Meta Business, then select ad account, Page, Pixel, and Instant Form."
      />
      {error ? <ErrorBanner message={error} /> : null}
      {!meta ? (
        <LoadingBlock />
      ) : (
        <div className="panel p-6">
          <p className="text-sm">
            Status:{" "}
            <strong className={meta.connected ? "text-signal-dim" : "text-danger"}>
              {meta.connected ? "Connected" : "Not connected"}
            </strong>
          </p>
          {meta.connected ? (
            <dl className="mt-4 grid gap-2 text-sm sm:grid-cols-2">
              <div><dt className="label">Ad account</dt><dd>{meta.adAccountId}</dd></div>
              <div><dt className="label">Page</dt><dd>{meta.pageId}</dd></div>
              <div><dt className="label">Pixel</dt><dd>{meta.pixelId || "—"}</dd></div>
              <div><dt className="label">Lead form</dt><dd>{meta.leadGenFormId || "—"}</dd></div>
            </dl>
          ) : null}
          <div className="mt-6 flex flex-wrap gap-2">
            <button className="btn-signal" onClick={startOAuth} disabled={busy}>
              {meta.connected ? "Reconnect Meta" : "Connect with Meta"}
            </button>
            {meta.connected ? (
              <button className="btn-ghost" onClick={disconnect} disabled={busy}>
                Disconnect
              </button>
            ) : null}
          </div>
        </div>
      )}

      {step === "pick" && nonce ? (
        <form onSubmit={complete} className="panel mt-6 grid gap-4 p-6 md:grid-cols-2">
          <h2 className="font-display text-xl font-semibold md:col-span-2">Select assets</h2>
          <div>
            <label className="label">Ad account</label>
            <select className="field" name="adAccountId" required>
              <option value="">Select…</option>
              {accounts.map((a) => (
                <option key={a.id} value={a.id}>{a.name} ({a.id})</option>
              ))}
            </select>
          </div>
          <div>
            <label className="label">Page</label>
            <select className="field" name="pageId" required>
              <option value="">Select…</option>
              {pages.map((p) => (
                <option key={p.id} value={p.id}>{p.name}</option>
              ))}
            </select>
          </div>
          <div>
            <label className="label">Pixel ID</label>
            <input className="field" name="pixelId" placeholder="Optional — paste if list empty" />
          </div>
          <div>
            <label className="label">Instant Form ID</label>
            <input className="field" name="leadGenFormId" placeholder="Optional" />
          </div>
          <button className="btn-primary md:col-span-2 md:w-fit" disabled={busy}>
            {busy ? "Saving…" : "Save connection"}
          </button>
        </form>
      ) : null}
    </div>
  );
}
