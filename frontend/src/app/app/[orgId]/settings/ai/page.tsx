"use client";

import { FormEvent, useEffect, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { ErrorBanner, LoadingBlock, PageHeader } from "@/components/ui";

type Credential = {
  id: string;
  scope: string;
  provider: string;
  label: string;
  defaultModel?: string;
  enabled: boolean;
  lastTestedAt?: string;
  lastTestOk?: boolean;
  maskedKey: string;
};

type AiStatus = {
  configured: boolean;
  code: string;
  managedAiEnabled?: boolean;
  platformKeyPresentButDisabled?: boolean;
  providers: string[];
};

type UsageReport = {
  requestsThisMonth: number;
  imagesThisMonth: number;
  estimatedCostUsdThisMonth: number;
  costNote: string;
  alert?: boolean;
  limits: {
    monthlyRequestLimit: number;
    monthlyImageLimit: number;
    monthlyBudgetUsd?: number | null;
    alertAtPercent: number;
  };
  byUser?: Array<{ userId: string; requests: number; images: number; estimatedCostUsd: number }>;
  byProvider?: Array<{ provider: string; requests: number; estimatedCostUsd: number }>;
};

type ModelCap = {
  provider: string;
  modelId: string;
  displayName: string;
  textGeneration: boolean;
  imageGeneration: boolean;
};

export default function AiProvidersSettingsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [status, setStatus] = useState<AiStatus | null>(null);
  const [creds, setCreds] = useState<Credential[]>([]);
  const [models, setModels] = useState<ModelCap[]>([]);
  const [usage, setUsage] = useState<UsageReport | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [msg, setMsg] = useState("");

  async function reload() {
    if (!token) return;
    const [s, c, m, u] = await Promise.all([
      api<AiStatus>(`/api/v1/orgs/${orgId}/ai/status`, { token }),
      api<Credential[]>(`/api/v1/orgs/${orgId}/ai/credentials`, { token }),
      api<ModelCap[]>(`/api/v1/orgs/${orgId}/ai/models`, { token }),
      api<UsageReport>(`/api/v1/orgs/${orgId}/ai/usage`, { token }),
    ]);
    setStatus(s);
    setCreds(c);
    setModels(m);
    setUsage(u);
  }

  useEffect(() => {
    if (!token) return;
    let cancelled = false;
    (async () => {
      try {
        const [s, c, m, u] = await Promise.all([
          api<AiStatus>(`/api/v1/orgs/${orgId}/ai/status`, { token }),
          api<Credential[]>(`/api/v1/orgs/${orgId}/ai/credentials`, { token }),
          api<ModelCap[]>(`/api/v1/orgs/${orgId}/ai/models`, { token }),
          api<UsageReport>(`/api/v1/orgs/${orgId}/ai/usage`, { token }),
        ]);
        if (cancelled) return;
        setStatus(s);
        setCreds(c);
        setModels(m);
        setUsage(u);
      } catch (e) {
        if (!cancelled) {
          setError(e instanceof ApiError ? e.message : "Failed to load AI settings");
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [orgId, token]);

  async function onAdd(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!token) return;
    setBusy(true);
    setError("");
    setMsg("");
    const fd = new FormData(e.currentTarget);
    try {
      await api(`/api/v1/orgs/${orgId}/ai/credentials`, {
        method: "POST",
        token,
        body: {
          scope: String(fd.get("scope")),
          provider: String(fd.get("provider")),
          label: String(fd.get("label") || fd.get("provider")),
          apiKey: String(fd.get("apiKey")),
          defaultModel: String(fd.get("defaultModel") || ""),
        },
      });
      (e.target as HTMLFormElement).reset();
      setMsg("Credential saved (encrypted at rest). Raw key is never shown again.");
      await reload();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not save credential");
    } finally {
      setBusy(false);
    }
  }

  async function testCred(id: string) {
    if (!token) return;
    setBusy(true);
    setError("");
    try {
      const res = await api<{ ok: boolean; detail: string }>(
        `/api/v1/orgs/${orgId}/ai/credentials/${id}/test`,
        { method: "POST", token, body: {} },
      );
      setMsg(res.ok ? "Connection successful" : res.detail || "Test failed");
      await reload();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Test failed");
    } finally {
      setBusy(false);
    }
  }

  async function removeCred(id: string) {
    if (!token) return;
    if (!confirm("Delete this credential? This cannot be undone.")) return;
    setBusy(true);
    try {
      await api(`/api/v1/orgs/${orgId}/ai/credentials/${id}`, { method: "DELETE", token });
      await reload();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Delete failed");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="space-y-6">
      <PageHeader
        title="AI Providers"
        subtitle="Bring your own OpenRouter, OpenAI, Anthropic, or Gemini keys. Keys are encrypted server-side and never returned in full."
      />
      <p className="text-sm">
        <Link className="text-signal-dim font-semibold" href={`/app/${orgId}/settings`}>
          ← Organization settings
        </Link>
      </p>
      {error ? <ErrorBanner message={error} /> : null}
      {msg ? <p className="rounded-xl bg-mist/80 px-4 py-3 text-sm font-semibold text-signal-dim">{msg}</p> : null}

      {!status ? (
        <LoadingBlock />
      ) : (
        <div className="panel p-5 text-sm">
          <p className="label">Status</p>
          <p className="mt-1 text-lg font-semibold">
            {status.configured ? "AI ready" : "AI configuration required"}
          </p>
          <p className="mt-1 text-ink-mute">
            Code: <code>{status.code}</code>
            {status.managedAiEnabled
              ? " · LeadOrbit-managed AI entitlement is enabled"
              : status.platformKeyPresentButDisabled
                ? " · Platform OPENAI_API_KEY is present but not used (managed AI off)"
                : ""}
          </p>
        </div>
      )}

      {usage ? (
        <div className="panel space-y-3 p-5 text-sm">
          <h2 className="font-display text-xl font-semibold">Usage this month</h2>
          <div className="grid gap-3 sm:grid-cols-3">
            <div>
              <p className="label">Requests</p>
              <p className="font-semibold">
                {usage.requestsThisMonth} / {usage.limits.monthlyRequestLimit}
              </p>
            </div>
            <div>
              <p className="label">Image ops</p>
              <p className="font-semibold">
                {usage.imagesThisMonth} / {usage.limits.monthlyImageLimit}
              </p>
            </div>
            <div>
              <p className="label">Estimated cost</p>
              <p className="font-semibold">${usage.estimatedCostUsdThisMonth.toFixed(4)}</p>
            </div>
          </div>
          <p className="text-xs text-ink-mute">{usage.costNote}</p>
          {usage.byProvider?.length ? (
            <ul className="text-xs">
              {usage.byProvider.map((p) => (
                <li key={p.provider}>
                  {p.provider}: {p.requests} requests · est ${p.estimatedCostUsd.toFixed(4)}
                </li>
              ))}
            </ul>
          ) : null}
        </div>
      ) : null}

      <div className="grid gap-6 lg:grid-cols-2">
        <form className="panel space-y-4 p-5" onSubmit={onAdd}>
          <h2 className="font-display text-xl font-semibold">Add provider</h2>
          <div>
            <label className="label" htmlFor="scope">
              Scope
            </label>
            <select id="scope" name="scope" className="field" defaultValue="organization">
              <option value="organization">Organization (admins)</option>
              <option value="personal">Personal (overrides org when you use AI)</option>
            </select>
          </div>
          <div>
            <label className="label" htmlFor="provider">
              Provider
            </label>
            <select id="provider" name="provider" className="field" defaultValue="openrouter">
              <option value="openrouter">OpenRouter (recommended gateway)</option>
              <option value="openai">OpenAI</option>
              <option value="anthropic">Anthropic</option>
              <option value="google">Google Gemini</option>
            </select>
          </div>
          <div>
            <label className="label" htmlFor="label">
              Label
            </label>
            <input id="label" name="label" className="field" placeholder="Production OpenRouter" />
          </div>
          <div>
            <label className="label" htmlFor="apiKey">
              API key
            </label>
            <input id="apiKey" name="apiKey" type="password" className="field" required autoComplete="off" />
          </div>
          <div>
            <label className="label" htmlFor="defaultModel">
              Default model (optional)
            </label>
            <input
              id="defaultModel"
              name="defaultModel"
              className="field"
              placeholder="openai/gpt-4o-mini"
            />
          </div>
          <button type="submit" className="btn-signal" disabled={busy}>
            {busy ? "Saving…" : "Save credential"}
          </button>
        </form>

        <div className="panel space-y-4 p-5">
          <h2 className="font-display text-xl font-semibold">Saved credentials</h2>
          {creds.length === 0 ? (
            <p className="text-sm text-ink-mute">No BYOK credentials yet.</p>
          ) : (
            <ul className="space-y-3">
              {creds.map((c) => (
                <li key={c.id} className="rounded-xl border border-ink/10 p-3 text-sm">
                  <p className="font-semibold">
                    {c.label || c.provider} · {c.scope}
                  </p>
                  <p className="text-ink-mute">
                    {c.provider} · {c.maskedKey}
                    {c.lastTestOk != null
                      ? c.lastTestOk
                        ? " · last test OK"
                        : " · last test failed"
                      : ""}
                  </p>
                  <div className="mt-2 flex flex-wrap gap-2">
                    <button type="button" className="btn-ghost" disabled={busy} onClick={() => testCred(c.id)}>
                      Test connection
                    </button>
                    <button
                      type="button"
                      className="btn-ghost text-danger"
                      disabled={busy}
                      onClick={() => removeCred(c.id)}
                    >
                      Delete
                    </button>
                  </div>
                </li>
              ))}
            </ul>
          )}
        </div>
      </div>

      <div className="panel p-5">
        <h2 className="font-display text-xl font-semibold">Verified model capabilities</h2>
        <p className="mt-1 text-sm text-ink-mute">
          Only models in this registry are offered for tasks. Capabilities are not inferred from names.
        </p>
        <div className="mt-4 overflow-x-auto">
          <table className="w-full text-left text-sm">
            <thead>
              <tr className="border-b border-ink/10 text-ink-mute">
                <th className="py-2 pr-3">Provider</th>
                <th className="py-2 pr-3">Model</th>
                <th className="py-2 pr-3">Text</th>
                <th className="py-2">Image</th>
              </tr>
            </thead>
            <tbody>
              {models.map((m) => (
                <tr key={`${m.provider}-${m.modelId}`} className="border-b border-ink/5">
                  <td className="py-2 pr-3">{m.provider}</td>
                  <td className="py-2 pr-3 font-medium">{m.displayName}</td>
                  <td className="py-2 pr-3">{m.textGeneration ? "Yes" : "—"}</td>
                  <td className="py-2">{m.imageGeneration ? "Yes" : "—"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </div>
    </div>
  );
}
