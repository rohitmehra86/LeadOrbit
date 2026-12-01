"use client";

import { FormEvent, Suspense, useEffect, useState } from "react";
import { useParams, useRouter, useSearchParams } from "next/navigation";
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
  const router = useRouter();
  const { token } = useAuth();
  const [meta, setMeta] = useState<MetaPublic | null>(null);
  const [error, setError] = useState(search.get("error") || "");
  const [nonce, setNonce] = useState(search.get("nonce") || "");
  const step = search.get("step") || (nonce ? "pick" : "status");
  const [accounts, setAccounts] = useState<Named[]>([]);
  const [pages, setPages] = useState<Named[]>([]);
  const [busy, setBusy] = useState(false);
  const [assetsLoading, setAssetsLoading] = useState(false);

  // Same as Thymeleaf: nonce alone is enough for asset APIs during OAuth return.
  const authToken = token || undefined;

  async function loadStatus() {
    if (!token) {
      setMeta({
        orgId,
        connected: false,
        adAccountId: null,
        pageId: null,
        pixelId: null,
        leadGenFormId: null,
      });
      return;
    }
    const res = await api<{ item: { connection: MetaPublic; connected: boolean } }>(
      `/api/v1/orgs/${orgId}/meta/status`,
      { token },
    );
    setMeta(res.item.connection);
  }

  useEffect(() => {
    loadStatus().catch((e) =>
      setError(e instanceof ApiError ? e.message : "Failed to load Meta status"),
    );
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, token]);

  useEffect(() => {
    if (step !== "pick" || !nonce) return;
    setAssetsLoading(true);
    api<{ adAccounts: Named[]; pages: Named[] }>(
      `/api/v1/orgs/${orgId}/meta/oauth/assets?nonce=${encodeURIComponent(nonce)}`,
      authToken ? { token: authToken } : {},
    )
      .then((r) => {
        setAccounts(r.adAccounts || []);
        setPages(r.pages || []);
      })
      .catch((e) =>
        setError(e instanceof ApiError ? e.message : "Failed to load Meta assets"),
      )
      .finally(() => setAssetsLoading(false));
  }, [orgId, token, step, nonce, authToken]);

  async function startOAuth() {
    if (!token) {
      setError("Sign in first, then connect Meta.");
      return;
    }
    setBusy(true);
    setError("");
    try {
      const res = await api<{ url: string; detail?: string }>(
        `/api/v1/orgs/${orgId}/meta/oauth/start`,
        {
          method: "POST",
          token,
        },
      );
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
      // Thymeleaf posted complete with nonce only; keep that working.
      await api(`/api/v1/orgs/${orgId}/meta/oauth/complete`, {
        method: "POST",
        token: authToken,
        body: {
          nonce,
          adAccountId: String(fd.get("adAccountId")),
          pageId: String(fd.get("pageId")),
          pixelId: String(fd.get("pixelId") || ""),
          leadGenFormId: String(fd.get("leadGenFormId") || ""),
        },
      });
      setNonce("");
      router.replace(`/app/${orgId}/meta?connected=1`);
      await loadStatus();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not save connection");
    } finally {
      setBusy(false);
    }
  }

  async function disconnect() {
    if (!token) return;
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

      {step === "pick" && nonce ? (
        <form onSubmit={complete} className="panel mt-2 grid gap-4 p-6 md:grid-cols-2">
          <h2 className="font-display text-xl font-semibold md:col-span-2">Select assets</h2>
          <p className="md:col-span-2 text-sm text-ink-mute">
            Same step as before: pick the ad account and Page from your Meta authorization.
          </p>
          {assetsLoading ? <LoadingBlock label="Loading Meta assets…" /> : null}
          <div>
            <label className="label">Ad account</label>
            <select className="field" name="adAccountId" required disabled={assetsLoading}>
              <option value="">Select…</option>
              {accounts.map((a) => (
                <option key={a.id} value={a.id}>
                  {a.name} ({a.id})
                </option>
              ))}
            </select>
          </div>
          <div>
            <label className="label">Page</label>
            <select className="field" name="pageId" required disabled={assetsLoading}>
              <option value="">Select…</option>
              {pages.map((p) => (
                <option key={p.id} value={p.id}>
                  {p.name}
                </option>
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
          <button className="btn-primary md:col-span-2 md:w-fit" disabled={busy || assetsLoading}>
            {busy ? "Saving…" : "Save connection"}
          </button>
        </form>
      ) : !meta ? (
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
              <div>
                <dt className="label">Ad account</dt>
                <dd>{meta.adAccountId}</dd>
              </div>
              <div>
                <dt className="label">Page</dt>
                <dd>{meta.pageId}</dd>
              </div>
              <div>
                <dt className="label">Pixel</dt>
                <dd>{meta.pixelId || "—"}</dd>
              </div>
              <div>
                <dt className="label">Lead form</dt>
                <dd>{meta.leadGenFormId || "—"}</dd>
              </div>
            </dl>
          ) : null}
          <div className="mt-6 flex flex-wrap gap-2">
            <button className="btn-signal" onClick={startOAuth} disabled={busy || !token}>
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
    </div>
  );
}
