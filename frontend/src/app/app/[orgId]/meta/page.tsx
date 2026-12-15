"use client";

import { FormEvent, Suspense, useEffect, useState } from "react";
import { useParams, useRouter, useSearchParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { MetaLeadgenSubscription, MetaPublic } from "@/lib/types";
import { ErrorBanner, LoadingBlock, PageHeader } from "@/components/ui";

type Named = { id: string; name: string };

const BILLING_NOTICE =
  "Your advertising campaigns run through your own Meta Ad Account. Meta bills your account directly. LeadOrbit does not collect your advertising spend.";

function leadgenLabel(status: string | null | undefined, connected: boolean): string {
  if (!connected) return "Not connected";
  switch (status) {
    case "subscribed":
      return "Subscribed";
    case "subscribing":
      return "Subscribing";
    case "failed":
      return "Subscription failed";
    case "reauth_required":
      return "Reauthorization required";
    case "none":
    default:
      return "Connected";
  }
}

function leadgenTone(status: string | null | undefined, connected: boolean): string {
  if (!connected) return "text-danger";
  if (status === "subscribed") return "text-signal-dim";
  if (status === "subscribing") return "text-ink";
  if (status === "reauth_required" || status === "failed") return "text-danger";
  return "text-ink";
}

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
  const { token, loading: authLoading } = useAuth();
  const [meta, setMeta] = useState<MetaPublic | null>(null);
  const [leadgen, setLeadgen] = useState<MetaLeadgenSubscription | null>(null);
  const [leadIntegrationReady, setLeadIntegrationReady] = useState(false);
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
  const [instagramError, setInstagramError] = useState("");
  const [businessId, setBusinessId] = useState("");
  const [adAccountId, setAdAccountId] = useState("");
  const [pageId, setPageId] = useState("");
  const [replaceExisting, setReplaceExisting] = useState(false);
  const [hasExistingMetaHint, setHasExistingMetaHint] = useState(false);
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
      setLeadgen(null);
      setLeadIntegrationReady(false);
      return;
    }
    const res = await api<{
      item: {
        connection: MetaPublic;
        connected: boolean;
        tokenUnreadable?: boolean;
        reconnectRequired?: string;
        demoMode?: boolean;
        demoModeAvailable?: boolean;
        billingNotice?: string;
        leadgenSubscription?: MetaLeadgenSubscription;
        leadIntegrationReady?: boolean;
      };
    }>(`/api/v1/orgs/${orgId}/meta/status`, { token });
    const connection = {
      ...res.item.connection,
      tokenUnreadable:
        res.item.connection.tokenUnreadable ?? Boolean(res.item.tokenUnreadable),
    };
    setMeta(connection);
    setDemoMode(Boolean(res.item.demoMode || res.item.demoModeAvailable));
    if (res.item.billingNotice) setBillingNotice(res.item.billingNotice);
    if (connection.tokenUnreadable) {
      setReplaceExisting(true);
      setHasExistingMetaHint(true);
      if (res.item.reconnectRequired) setError(res.item.reconnectRequired);
    } else if (connection.connected) {
      setHasExistingMetaHint(true);
    }
    const connectedFlag = search.get("connected");
    const leadgenFlag = search.get("leadgen");
    if (connectedFlag === "1" && connection.connected && !connection.tokenUnreadable) {
      if (leadgenFlag === "reauth") {
        setError(
          "Meta connected, but Page leadgen needs reauthorization. Use Reconnect Meta and approve pages_manage_metadata, pages_show_list, and leads_retrieval.",
        );
      } else if (leadgenFlag === "failed") {
        setError(
          "Meta connected, but Page leadgen subscription failed. Use Retry Subscription after fixing Meta access.",
        );
      } else {
        // Clear leftover decrypt / replaceExisting banners after a successful reconnect.
        setError("");
      }
    }
    const sub =
      res.item.leadgenSubscription ||
      ({
        status: res.item.connection.leadgenSubscriptionStatus || "none",
        subscribedFields: res.item.connection.leadgenSubscribedFields,
        lastAttemptAt: res.item.connection.leadgenLastAttemptAt,
        lastSuccessAt: res.item.connection.leadgenLastSuccessAt,
        lastErrorCode: res.item.connection.leadgenLastErrorCode,
        lastErrorMessage: res.item.connection.leadgenLastErrorMessage,
        retryStatus: res.item.connection.leadgenRetryStatus,
        pageAccessTokenPresent: res.item.connection.pageAccessTokenPresent,
        leadIntegrationReady: res.item.leadIntegrationReady,
      } satisfies MetaLeadgenSubscription);
    setLeadgen(sub);
    setLeadIntegrationReady(
      Boolean(
        res.item.leadIntegrationReady ??
          (res.item.connection.connected &&
            res.item.connection.leadgenSubscriptionStatus === "subscribed"),
      ),
    );
  }

  useEffect(() => {
    loadStatus().catch((e) =>
      setError(e instanceof ApiError ? e.message : "Failed to load Meta status"),
    );
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, token]);

  useEffect(() => {
    if (step !== "pick" || !nonce) return;
    // Wait for JWT hydrate so we do not race an unauthenticated call on staging
    // (API_AUTH_REQUIRED=true). Assets also work with nonce alone once Security permits GET.
    if (authLoading) return;
    let cancelled = false;
    setAssetsLoading(true);
    setError("");
    api<{ businesses?: Named[]; adAccounts: Named[]; pages: Named[] }>(
      assetsQuery(businessId ? { businessId } : {}),
      authToken ? { token: authToken } : {},
    )
      .then((r) => {
        if (cancelled) return;
        setBusinesses(r.businesses || []);
        setAccounts(r.adAccounts || []);
        setPages(r.pages || []);
      })
      .catch((e) => {
        if (cancelled) return;
        const msg = e instanceof ApiError ? e.message : "Failed to load Meta assets";
        if (e instanceof ApiError && e.status === 401) {
          setError(
            "Sign in to LeadOrbit to finish connecting Meta, then reopen this pick link or reconnect Meta.",
          );
          return;
        }
        setError(msg);
      })
      .finally(() => {
        if (!cancelled) setAssetsLoading(false);
      });
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, step, nonce, businessId, authLoading, authToken]);

  useEffect(() => {
    if (step !== "pick" || !nonce) return;
    if (authLoading) return;
    if (!adAccountId && !pageId) {
      setPixels([]);
      setForms([]);
      setInstagram([]);
      setPixelError("");
      setFormError("");
      setInstagramError("");
      return;
    }
    let cancelled = false;
    setDependentLoading(true);
    setPixelError("");
    setFormError("");
    setInstagramError("");
    api<{
      pixels?: Named[];
      leadForms?: Named[];
      instagramAccounts?: Named[];
      pixelError?: string | null;
      leadFormError?: string | null;
      instagramError?: string | null;
    }>(
      assetsQuery({
        adAccountId,
        pageId,
      }),
      authToken ? { token: authToken } : {},
    )
      .then((r) => {
        if (cancelled) return;
        setPixels(r.pixels || []);
        setForms(r.leadForms || []);
        setInstagram(r.instagramAccounts || []);
        setPixelError(r.pixelError || "");
        setFormError(r.leadFormError || "");
        setInstagramError(r.instagramError || "");
      })
      .catch((e) => {
        if (cancelled) return;
        setError(
          e instanceof ApiError ? e.message : "Failed to load Pixels / Instant Forms",
        );
      })
      .finally(() => {
        if (!cancelled) setDependentLoading(false);
      });
    return () => {
      cancelled = true;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, step, nonce, adAccountId, pageId, authLoading, authToken]);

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
    if (!authToken) {
      const returnTo = encodeURIComponent(
        `/app/${orgId}/meta?step=pick&nonce=${encodeURIComponent(nonce)}`,
      );
      setError("Sign in to LeadOrbit to save this Meta connection.");
      setBusy(false);
      router.push(`/login?next=${returnTo}`);
      return;
    }
    const fd = new FormData(e.currentTarget);
    const selectedBusiness = businesses.find((b) => b.id === businessId);
    const selectedIg = instagram.find((i) => i.id === String(fd.get("igUserId") || ""));
    // Always replace when a row already exists / is unreadable — checkbox is confirmation UI.
    const shouldReplace = Boolean(
      meta?.connected || meta?.tokenUnreadable || replaceExisting || hasExistingMetaHint,
    );
    try {
      const res = await api<{
        item: MetaPublic;
        leadgenSubscription?: MetaLeadgenSubscription;
        leadIntegrationReady?: boolean;
      }>(`/api/v1/orgs/${orgId}/meta/oauth/complete`, {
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
          replaceExisting: shouldReplace,
        },
      });
      setNonce("");
      if (res.leadgenSubscription) setLeadgen(res.leadgenSubscription);
      setLeadIntegrationReady(Boolean(res.leadIntegrationReady));
      const subStatus = res.leadgenSubscription?.status;
      // Hard navigation leaves the OAuth pick shell and lands in the main app Integrations page.
      const params = new URLSearchParams({ connected: "1" });
      if (subStatus === "reauth_required") params.set("leadgen", "reauth");
      else if (subStatus === "failed") params.set("leadgen", "failed");
      window.location.assign(`/app/${orgId}/meta?${params.toString()}`);
      return;
    } catch (err) {
      const msg = err instanceof ApiError ? err.message : "Could not save connection";
      setError(msg);
      if (/replaceExisting|already connected/i.test(msg)) {
        setReplaceExisting(true);
        setHasExistingMetaHint(true);
      }
    } finally {
      setBusy(false);
    }
  }

  async function disconnect() {
    if (!token) return;
    setBusy(true);
    setError("");
    try {
      await api(`/api/v1/orgs/${orgId}/meta/oauth/disconnect`, { method: "POST", token });
      setHasExistingMetaHint(false);
      setReplaceExisting(false);
      await loadStatus();
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Disconnect failed");
    } finally {
      setBusy(false);
    }
  }

  /** Clears broken ciphertext then starts a fresh Meta OAuth (required after key mismatch). */
  async function disconnectAndReconnect() {
    if (!token) {
      setError("Sign in first, then reconnect Meta.");
      return;
    }
    setBusy(true);
    setError("");
    try {
      await api(`/api/v1/orgs/${orgId}/meta/oauth/disconnect`, { method: "POST", token });
      setHasExistingMetaHint(false);
      setReplaceExisting(false);
      setMeta({
        orgId,
        connected: false,
        adAccountId: null,
        pageId: null,
        pixelId: null,
        leadGenFormId: null,
      });
      await startOAuth();
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Could not disconnect and reconnect Meta");
      setBusy(false);
    }
  }

  async function retrySubscription() {
    if (!token) return;
    setBusy(true);
    setError("");
    try {
      const res = await api<{ item: MetaLeadgenSubscription }>(
        `/api/v1/orgs/${orgId}/meta/leadgen-subscription/retry`,
        { method: "POST", token },
      );
      setLeadgen(res.item);
      setLeadIntegrationReady(Boolean(res.item.leadIntegrationReady));
      if (res.item.status !== "subscribed") {
        setError(
          res.item.lastErrorMessage ||
            res.item.detail ||
            "Subscription retry did not succeed. Reconnect Meta if permissions are missing.",
        );
      }
      await loadStatus();
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Retry subscription failed");
      await loadStatus().catch(() => undefined);
    } finally {
      setBusy(false);
    }
  }

  const subStatus = leadgen?.status || meta?.leadgenSubscriptionStatus || "none";
  const showRetry =
    meta?.connected &&
    (subStatus === "failed" || subStatus === "reauth_required" || subStatus === "none");

  // Same rule as the wizard and the launch service: all four are needed to create a campaign.
  const publishMissing = [
    !meta?.adAccountId && "Ad Account",
    !meta?.pageId && "Page",
    !meta?.pixelId && "Pixel",
  ].filter((x): x is string => Boolean(x));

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
            save. Saving a Page also stores its access token securely and subscribes the Page to
            Instant Form leadgen.
          </p>
          {!authLoading && !authToken ? (
            <p className="md:col-span-2 rounded-xl border border-amber-300 bg-amber-50 px-4 py-3 text-sm text-amber-950">
              You are not signed in to LeadOrbit. Asset lists can still load from your Meta OAuth
              session, but saving requires a LeadOrbit login.{" "}
              <a
                className="font-semibold text-signal-dim underline"
                href={`/login?next=${encodeURIComponent(`/app/${orgId}/meta?step=pick&nonce=${nonce}`)}`}
              >
                Sign in to continue
              </a>
              .
            </p>
          ) : null}
          {assetsLoading || authLoading ? <LoadingBlock label="Loading Meta assets…" /> : null}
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
            <label className="label">
              Instagram (linked to Page)
              <span className="ml-1.5 font-normal normal-case tracking-normal">to publish on Instagram too</span>
            </label>
            <select
              key={instagram.map((i) => i.id).join(",")}
              className="field"
              name="igUserId"
              disabled={dependentLoading || !pageId}
              defaultValue={instagram.length === 1 ? instagram[0].id : ""}
            >
              <option value="">None — Facebook Page identity only</option>
              {instagram.map((i) => (
                <option key={i.id} value={i.id}>
                  {i.name} ({i.id})
                </option>
              ))}
            </select>
            {instagramError && pageId && !dependentLoading ? (
              <p className="mt-1 text-xs text-ink/70">
                Instagram unavailable — you can still save (ads will run on Facebook only). {instagramError}
              </p>
            ) : pageId && !dependentLoading && instagram.length === 0 ? (
              <p className="mt-1 text-xs text-ink/70">
                No Instagram account is linked to this Page. Switch Instagram to a Professional account and
                link it in Meta Business Settings → Accounts → Instagram accounts, then reconnect.
              </p>
            ) : null}
          </div>
          <div>
            <label className="label">
              Pixel <span className="text-danger">*</span>
              <span className="ml-1.5 font-normal normal-case tracking-normal">required to publish ads</span>
            </label>
            {pixels.length > 0 ? (
              <select className="field" name="pixelId" disabled={dependentLoading} defaultValue={pixels.length === 1 ? pixels[0].id : ""}>
                <option value="">Select a Pixel</option>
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
                      : "Paste your Pixel ID"
                }
                disabled={!adAccountId || dependentLoading}
              />
            )}
            {pixelError && adAccountId && !dependentLoading ? (
              <p className="mt-1 text-xs text-ink-mute">{pixelError}</p>
            ) : null}
            {adAccountId && !dependentLoading && pixels.length === 0 ? (
              <p className="mt-1 text-xs text-ink-mute">
                No Pixel found for this ad account. Create one in Meta Events Manager (Connect data sources → Web)
                and link it to this ad account, or paste its ID here. You can save without one, but you can&apos;t
                publish ads until a Pixel is set.
              </p>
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
          {replaceExisting || meta?.connected || meta?.tokenUnreadable || hasExistingMetaHint ? (
            <label className="md:col-span-2 flex items-start gap-2 text-sm">
              <input
                type="checkbox"
                checked={replaceExisting || Boolean(meta?.tokenUnreadable)}
                onChange={(e) => {
                  setReplaceExisting(e.target.checked);
                  if (e.target.checked) {
                    setError((prev) =>
                      /already connected|replaceExisting/i.test(prev) ? "" : prev,
                    );
                  }
                }}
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
          {meta.tokenUnreadable ? (
            <div className="mb-4 rounded-xl border border-amber-400 bg-amber-50 px-4 py-3 text-sm text-amber-950">
              <p className="font-semibold">Meta tokens cannot be read on this server</p>
              <p className="mt-1">
                The encryption key used to store Meta tokens no longer matches{" "}
                <code className="text-xs">TOKEN_ENCRYPTION_KEY</code> on Render (or the key was
                never set when tokens were saved). Disconnect this broken connection, confirm the
                key is stable on the server, then connect Meta again.
              </p>
              <div className="mt-3 flex flex-wrap gap-2">
                <button
                  type="button"
                  className="btn-signal"
                  disabled={busy}
                  onClick={() => void disconnectAndReconnect()}
                >
                  {busy ? "Working…" : "Disconnect & reconnect Meta"}
                </button>
                <button
                  type="button"
                  className="btn-ghost"
                  disabled={busy}
                  onClick={() => void disconnect()}
                >
                  Disconnect only
                </button>
              </div>
            </div>
          ) : null}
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
            Connection:{" "}
            <strong
              className={
                meta.tokenUnreadable
                  ? "text-danger"
                  : meta.connected
                    ? "text-signal-dim"
                    : "text-danger"
              }
            >
              {meta.tokenUnreadable
                ? "Unreadable — reconnect required"
                : meta.connected
                  ? "Connected"
                  : "Not connected"}
            </strong>
          </p>
          {meta.connected ? (
            <>
              <p className="mt-2 text-sm">
                Leadgen subscription:{" "}
                <strong className={leadgenTone(subStatus, meta.connected)}>
                  {leadgenLabel(subStatus, meta.connected)}
                </strong>
              </p>
              <p className="mt-1 text-sm">
                Ready to publish ads:{" "}
                <strong className={publishMissing.length === 0 ? "text-signal-dim" : "text-danger"}>
                  {publishMissing.length === 0 ? "Yes" : "No"}
                </strong>
                {publishMissing.length ? (
                  <span className="text-ink-mute">
                    {" "}
                    — missing: {publishMissing.join(", ")}. Click &ldquo;
                    {subStatus === "reauth_required" ? "Reconnect Meta (reauthorize)" : "Switch / reconnect Meta"}
                    &rdquo; and pick {publishMissing.length === 1 ? "it" : "them"} on the next screen.
                  </span>
                ) : null}
              </p>
              <p className="mt-1 text-sm">
                Lead integration ready:{" "}
                <strong className={leadIntegrationReady ? "text-signal-dim" : "text-danger"}>
                  {leadIntegrationReady ? "Yes" : "No"}
                </strong>
                {!leadIntegrationReady ? (
                  <span className="text-ink-mute">
                    {" "}
                    — Instant Form leads will not be treated as fully wired until the Page is
                    subscribed to leadgen.
                  </span>
                ) : null}
              </p>
            </>
          ) : null}
          {meta.connected || meta.tokenUnreadable ? (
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
                <dd>{meta.adAccountId || "—"}</dd>
              </div>
              <div>
                <dt className="label">Page</dt>
                <dd>{meta.pageId || "—"}</dd>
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
                <dd className={meta.pixelId ? undefined : "font-semibold text-danger"}>
                  {meta.pixelId || "Not selected — needed to publish ads"}
                </dd>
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
              <div>
                <dt className="label">Page access token</dt>
                <dd>
                  {meta.pageAccessTokenPresent || leadgen?.pageAccessTokenPresent
                    ? "Stored (encrypted)"
                    : "Missing"}
                </dd>
              </div>
              <div>
                <dt className="label">Subscribed fields</dt>
                <dd>{leadgen?.subscribedFields || meta.leadgenSubscribedFields || "—"}</dd>
              </div>
              {leadgen?.lastErrorMessage || meta.leadgenLastErrorMessage ? (
                <div className="sm:col-span-2">
                  <dt className="label">Subscription error</dt>
                  <dd className="text-danger">
                    {leadgen?.lastErrorMessage || meta.leadgenLastErrorMessage}
                    {subStatus === "reauth_required" ? (
                      <span className="mt-1 block text-ink-mute">
                        Reconnect Meta and approve pages_manage_metadata, pages_show_list, and
                        leads_retrieval, then retry subscription.
                      </span>
                    ) : null}
                  </dd>
                </div>
              ) : null}
            </dl>
          ) : null}
          <div className="mt-6 flex flex-wrap gap-2">
            <button className="btn-signal" onClick={startOAuth} disabled={busy || !token}>
              {meta.connected
                ? subStatus === "reauth_required"
                  ? "Reconnect Meta (reauthorize)"
                  : "Switch / reconnect Meta"
                : "Connect Meta Account"}
            </button>
            {showRetry && subStatus !== "reauth_required" ? (
              <button className="btn-primary" onClick={retrySubscription} disabled={busy || !token}>
                {busy ? "Retrying…" : "Retry Subscription"}
              </button>
            ) : null}
            {showRetry && subStatus === "reauth_required" ? (
              <button className="btn-ghost" onClick={retrySubscription} disabled={busy || !token}>
                Retry after reconnect
              </button>
            ) : null}
            {meta.connected || meta.tokenUnreadable ? (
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
