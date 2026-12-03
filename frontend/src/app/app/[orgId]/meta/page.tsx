"use client";

import { FormEvent, Suspense, useEffect, useState } from "react";
import { useParams, useRouter, useSearchParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { MetaPublic } from "@/lib/types";
import { ErrorBanner, LoadingBlock, PageHeader } from "@/components/ui";

type Named = { id: string; name: string };

const BILLING_NOTICE =
  "Your advertising campaigns run through your own Meta Ad Account. Meta bills your account directly. LeadOrbit does not collect your advertising spend.";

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
  const [demoMode, setDemoMode] = useState(false);
  const [billingNotice, setBillingNotice] = useState(BILLING_NOTICE);
  const [error, setError] = useState(search.get("error") || "");
  const [nonce, setNonce] = useState(search.get("nonce") || "");
  const step = search.get("step") || (nonce ? "pick" : "status");
  const [businesses, setBusinesses] = useState<Named[]>([]);
  const [accounts, setAccounts] = useState<Named[]>([]);
  const [pages, setPages] = useState<Named[]>([]);
  const [pixels, setPixels] = useState<Named[]>([]);
  const [forms, setForms] = useState<Named[]>([]);
  const [instagram, setInstagram] = useState<Named[]>([]);
  const [pixelError, setPixelError] = useState("");
  const [formError, setFormError] = useState("");
  const [businessId, setBusinessId] = useState("");
  const [adAccountId, setAdAccountId] = useState("");
  const [pageId, setPageId] = useState("");
  const [replaceExisting, setReplaceExisting] = useState(false);
  const [busy, setBusy] = useState(false);
  const [assetsLoading, setAssetsLoading] = useState(false);
  const [dependentLoading, setDependentLoading] = useState(false);

  const authToken = token || undefined;

  function assetsQuery(extra: Record<string, string> = {}) {
    const q = new URLSearchParams();
    if (nonce) q.set("nonce", nonce);
    for (const [k, v] of Object.entries(extra)) {
      if (v) q.set(k, v);
    }
    const qs = q.toString();
    return `/api/v1/orgs/${orgId}/meta/oauth/assets${qs ? `?${qs}` : ""}`;
  }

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
    const res = await api<{
      item: {
        connection: MetaPublic;
        connected: boolean;
        demoMode?: boolean;
        demoModeAvailable?: boolean;
        billingNotice?: string;
      };
    }>(`/api/v1/orgs/${orgId}/meta/status`, { token });
    setMeta(res.item.connection);
    setDemoMode(Boolean(res.item.demoMode || res.item.demoModeAvailable));
    if (res.item.billingNotice) setBillingNotice(res.item.billingNotice);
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
    api<{ businesses?: Named[]; adAccounts: Named[]; pages: Named[] }>(
      assetsQuery(businessId ? { businessId } : {}),
      authToken ? { token: authToken } : {},
    )
      .then((r) => {
        setBusinesses(r.businesses || []);
        setAccounts(r.adAccounts || []);
        setPages(r.pages || []);
      })
      .catch((e) =>
        setError(e instanceof ApiError ? e.message : "Failed to load Meta assets"),
      )
      .finally(() => setAssetsLoading(false));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, step, nonce, businessId]);

  useEffect(() => {
    if (step !== "pick" || !nonce) return;
    if (!adAccountId && !pageId) {
      setPixels([]);
      setForms([]);
      setInstagram([]);
      setPixelError("");
      setFormError("");
      return;
    }
    setDependentLoading(true);
    setPixelError("");
    setFormError("");
    api<{
      pixels?: Named[];
      leadForms?: Named[];
      instagramAccounts?: Named[];
      pixelError?: string | null;
      leadFormError?: string | null;
    }>(
      assetsQuery({
        adAccountId,
        pageId,
      }),
      authToken ? { token: authToken } : {},
    )
      .then((r) => {
        setPixels(r.pixels || []);
        setForms(r.leadForms || []);
        setInstagram(r.instagramAccounts || []);
        setPixelError(r.pixelError || "");
        setFormError(r.leadFormError || "");
      })
      .catch((e) =>
        setError(
          e instanceof ApiError ? e.message : "Failed to load Pixels / Instant Forms",
        ),
      )
      .finally(() => setDependentLoading(false));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, step, nonce, adAccountId, pageId]);

  async function startOAuth() {
    if (!token) {
      setError("Sign in first, then connect Meta.");
      return;
    }
    setBusy(true);
    setError("");
    try {
      const res = await api<{ url: string; detail?: string; status?: string }>(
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
      if (res.status === "demo") setDemoMode(true);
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
    const selectedBusiness = businesses.find((b) => b.id === businessId);
    const selectedIg = instagram.find((i) => i.id === String(fd.get("igUserId") || ""));
    try {
      await api(`/api/v1/orgs/${orgId}/meta/oauth/complete`, {
        method: "POST",
        token: authToken,
        body: {
          nonce,
          businessId,
          businessName: selectedBusiness?.name || "",
          adAccountId: String(fd.get("adAccountId")),
          pageId: String(fd.get("pageId")),
          igUserId: String(fd.get("igUserId") || ""),
          igUsername: selectedIg?.name || "",
          pixelId: String(fd.get("pixelId") || ""),
          leadGenFormId: String(fd.get("leadGenFormId") || ""),
          replaceExisting: meta?.connected || replaceExisting ? "true" : "false",
        },
      });
      setNonce("");
      router.replace(`/app/${orgId}/meta?connected=1`);
      await loadStatus();
    } catch (err) {
      const msg = err instanceof ApiError ? err.message : "Could not save connection";
      setError(msg);
      if (msg.toLowerCase().includes("replaceexisting")) {
        setReplaceExisting(true);
      }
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
        title="Meta Ads integration"
        subtitle="Connect your own Meta Business Portfolio and Ad Account. LeadOrbit never asks for Meta App credentials."
      />
      <p className="mb-4 rounded-xl border border-ink/10 bg-white/60 px-4 py-3 text-sm text-ink-mute">
        {billingNotice}
      </p>
      {error ? <ErrorBanner message={error} /> : null}

      {step === "pick" && nonce ? (
        <form onSubmit={complete} className="panel mt-2 grid gap-4 p-6 md:grid-cols-2">
          <h2 className="font-display text-xl font-semibold md:col-span-2">Select your Meta assets</h2>
          <p className="md:col-span-2 text-sm text-ink-mute">
            These are assets from your Facebook login — not LeadOrbit&apos;s ad account. Review, then
            save.
          </p>
          {assetsLoading ? <LoadingBlock label="Loading Meta assets…" /> : null}
          {businesses.length > 0 ? (
            <div className="md:col-span-2">
              <label className="label">Business Portfolio</label>
              <select
                className="field"
                value={businessId}
                onChange={(e) => {
                  setBusinessId(e.target.value);
                  setAdAccountId("");
                }}
                disabled={assetsLoading}
              >
                <option value="">All accessible ad accounts</option>
                {businesses.map((b) => (
                  <option key={b.id} value={b.id}>
                    {b.name} ({b.id})
                  </option>
                ))}
              </select>
            </div>
          ) : null}
          <div>
            <label className="label">Ad account</label>
            <select
              className="field"
              name="adAccountId"
              required
              disabled={assetsLoading}
              value={adAccountId}
              onChange={(e) => setAdAccountId(e.target.value)}
            >
              <option value="">Select…</option>
              {accounts.map((a) => (
                <option key={a.id} value={a.id}>
                  {a.name} ({a.id})
                </option>
              ))}
            </select>
          </div>
          <div>
            <label className="label">Facebook Page</label>
            <select
              className="field"
              name="pageId"
              required
              disabled={assetsLoading}
              value={pageId}
              onChange={(e) => setPageId(e.target.value)}
            >
              <option value="">Select…</option>
              {pages.map((p) => (
                <option key={p.id} value={p.id}>
                  {p.name}
                </option>
              ))}
            </select>
          </div>
          <div>
            <label className="label">Instagram (linked to Page)</label>
            <select className="field" name="igUserId" disabled={dependentLoading || !pageId}>
              <option value="">Optional</option>
              {instagram.map((i) => (
                <option key={i.id} value={i.id}>
                  {i.name} ({i.id})
                </option>
              ))}
            </select>
          </div>
          <div>
            <label className="label">Pixel</label>
            {pixels.length > 0 ? (
              <select className="field" name="pixelId" disabled={dependentLoading}>
                <option value="">Optional — select Pixel</option>
                {pixels.map((p) => (
                  <option key={p.id} value={p.id}>
                    {p.name} ({p.id})
                  </option>
                ))}
              </select>
            ) : (
              <input
                className="field"
                name="pixelId"
                placeholder={
                  !adAccountId
                    ? "Select an ad account first"
                    : dependentLoading
                      ? "Loading Pixels…"
                      : "Optional"
                }
                disabled={!adAccountId || dependentLoading}
              />
            )}
            {pixelError && adAccountId && !dependentLoading ? (
              <p className="mt-1 text-xs text-ink-mute">{pixelError}</p>
            ) : null}
          </div>
          <div>
            <label className="label">Instant Form</label>
            {forms.length > 0 ? (
              <select className="field" name="leadGenFormId" disabled={dependentLoading}>
                <option value="">Optional — select Instant Form</option>
                {forms.map((f) => (
                  <option key={f.id} value={f.id}>
                    {f.name} ({f.id})
                  </option>
                ))}
              </select>
            ) : (
              <input
                className="field"
                name="leadGenFormId"
                placeholder={!pageId ? "Select a Page first" : "Optional"}
                disabled={!pageId || dependentLoading}
              />
            )}
            {formError && pageId && !dependentLoading ? (
              <p className="mt-1 text-xs text-ink-mute">{formError}</p>
            ) : null}
          </div>
          {replaceExisting || meta?.connected ? (
            <label className="md:col-span-2 flex items-start gap-2 text-sm">
              <input
                type="checkbox"
                checked={replaceExisting}
                onChange={(e) => setReplaceExisting(e.target.checked)}
              />
              <span>
                Replace the existing Meta connection for this organization (account switch).
              </span>
            </label>
          ) : null}
          <button className="btn-primary md:col-span-2 md:w-fit" disabled={busy || assetsLoading}>
            {busy ? "Saving…" : "Save connection"}
          </button>
        </form>
      ) : !meta ? (
        <LoadingBlock />
      ) : (
        <div className="panel p-6">
          {demoMode ? (
            <p className="mb-4 rounded-xl border border-amber-500/30 bg-amber-50 px-3 py-2 text-sm text-amber-900">
              Isolated demo mode (local/dev). Production requires LeadOrbit platform Meta App
              credentials on the server — customers never enter App ID/Secret.
            </p>
          ) : (
            <p className="mb-4 text-sm text-ink-mute">
              Connect when ready. Meta is optional during registration — you can skip and return
              here anytime.
            </p>
          )}
          <p className="text-sm">
            Status:{" "}
            <strong className={meta.connected ? "text-signal-dim" : "text-danger"}>
              {meta.connected ? "Connected" : "Not connected"}
            </strong>
          </p>
          {meta.connected ? (
            <dl className="mt-4 grid gap-2 text-sm sm:grid-cols-2">
              {meta.metaUserName || meta.metaUserId ? (
                <div className="sm:col-span-2">
                  <dt className="label">Facebook account</dt>
                  <dd>
                    {meta.metaUserName || "Connected user"}
                    {meta.metaUserId ? (
                      <span className="text-ink-mute"> ({meta.metaUserId})</span>
                    ) : null}
                  </dd>
                </div>
              ) : null}
              <div>
                <dt className="label">Business Portfolio</dt>
                <dd>
                  {(meta as MetaPublic & { businessName?: string }).businessName ||
                    (meta as MetaPublic & { businessId?: string }).businessId ||
                    "—"}
                </dd>
              </div>
              <div>
                <dt className="label">Ad account</dt>
                <dd>{meta.adAccountId}</dd>
              </div>
              <div>
                <dt className="label">Page</dt>
                <dd>{meta.pageId}</dd>
              </div>
              <div>
                <dt className="label">Instagram</dt>
                <dd>
                  {(meta as MetaPublic & { igUsername?: string }).igUsername ||
                    (meta as MetaPublic & { igUserId?: string }).igUserId ||
                    "—"}
                </dd>
              </div>
              <div>
                <dt className="label">Pixel</dt>
                <dd>{meta.pixelId || "—"}</dd>
              </div>
              <div>
                <dt className="label">Lead form</dt>
                <dd>{meta.leadGenFormId || "—"}</dd>
              </div>
              <div>
                <dt className="label">Token</dt>
                <dd>
                  {(meta as MetaPublic & { tokenKind?: string }).tokenKind || "—"}
                  {(meta as MetaPublic & { tokenExpiresAt?: string }).tokenExpiresAt
                    ? ` · expires ${(meta as MetaPublic & { tokenExpiresAt?: string }).tokenExpiresAt}`
                    : ""}
                </dd>
              </div>
            </dl>
          ) : null}
          <div className="mt-6 flex flex-wrap gap-2">
            <button className="btn-signal" onClick={startOAuth} disabled={busy || !token}>
              {meta.connected ? "Switch / reconnect Meta" : "Connect Meta Account"}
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
