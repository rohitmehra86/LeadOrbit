"use client";

import { FormEvent, useEffect, useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError, apiBase } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { ErrorBanner, PageHeader } from "@/components/ui";

type Template = {
  id: string;
  name: string;
  primaryText: string;
  headline: string;
  description: string;
  callToAction: string;
};

export default function MarketingPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [templates, setTemplates] = useState<Template[]>([]);
  const [error, setError] = useState("");
  const [plan, setPlan] = useState<Record<string, unknown> | null>(null);
  const [result, setResult] = useState<Record<string, unknown> | null>(null);
  const [busy, setBusy] = useState(false);
  const [form, setForm] = useState({
    name: "Flat by VRS — Rajpura Leads",
    geo: "Rajpura",
    budgetAmount: "500",
    currency: "INR",
    primaryText: "",
    headline: "",
    description: "",
    callToAction: "LEARN_MORE",
    imageUrl: "",
    templateKey: "urgency",
  });

  useEffect(() => {
    api<{ items: Template[] }>("/api/v1/meta/creative-templates")
      .then((r) => {
        setTemplates(r.items || []);
        const t = r.items?.[0];
        if (t) {
          setForm((f) => ({
            ...f,
            templateKey: t.id,
            primaryText: t.primaryText,
            headline: t.headline,
            description: t.description,
            callToAction: t.callToAction,
          }));
        }
      })
      .catch(() => undefined);
  }, []);

  function applyTemplate(key: string) {
    const t = templates.find((x) => x.id === key);
    if (!t) return;
    setForm((f) => ({
      ...f,
      templateKey: key,
      primaryText: t.primaryText.replaceAll("{name}", f.name).replaceAll("{geo}", f.geo),
      headline: t.headline.replaceAll("{name}", f.name).replaceAll("{geo}", f.geo),
      description: t.description,
      callToAction: t.callToAction,
    }));
  }

  async function prepare(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError("");
    setResult(null);
    try {
      const res = await api<{ item: { plan: Record<string, unknown> } }>(
        `/api/v1/orgs/${orgId}/meta/launch`,
        {
          method: "POST",
          token,
          body: {
            action: "prepare",
            name: form.name,
            geo: form.geo,
            budgetAmount: Number(form.budgetAmount),
            currency: form.currency,
            primaryText: form.primaryText,
            headline: form.headline,
            description: form.description,
            callToAction: form.callToAction,
            imageUrl: form.imageUrl || undefined,
            templateKey: form.templateKey,
          },
        },
      );
      setPlan(res.item.plan);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Prepare failed");
    } finally {
      setBusy(false);
    }
  }

  async function approve() {
    if (!plan) return;
    setBusy(true);
    setError("");
    try {
      const res = await api<Record<string, unknown>>(`/api/v1/orgs/${orgId}/meta/launch`, {
        method: "POST",
        token,
        body: { action: "approve", plan },
      });
      setResult(res);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Approve failed");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div>
      <PageHeader
        title="Marketing campaign builder"
        subtitle="Prepare a PAUSED Meta website-lead campaign, review the plan, then approve to create objects in Ads Manager."
      />
      {error ? <ErrorBanner message={error} /> : null}

      <form onSubmit={prepare} className="grid gap-6 lg:grid-cols-[1.1fr_0.9fr]">
        <div className="panel space-y-4 p-5">
          <div className="grid gap-3 md:grid-cols-2">
            <div className="md:col-span-2">
              <label className="label">Campaign name</label>
              <input className="field" value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} required />
            </div>
            <div>
              <label className="label">Geo</label>
              <input className="field" value={form.geo} onChange={(e) => setForm({ ...form, geo: e.target.value })} required />
            </div>
            <div>
              <label className="label">Daily budget</label>
              <input className="field" value={form.budgetAmount} onChange={(e) => setForm({ ...form, budgetAmount: e.target.value })} required />
            </div>
            <div>
              <label className="label">Template</label>
              <select
                className="field"
                value={form.templateKey}
                onChange={(e) => applyTemplate(e.target.value)}
              >
                {templates.map((t) => (
                  <option key={t.id} value={t.id}>{t.name || t.id}</option>
                ))}
              </select>
            </div>
            <div>
              <label className="label">Image URL</label>
              <input className="field" value={form.imageUrl} onChange={(e) => setForm({ ...form, imageUrl: e.target.value })} placeholder="https://… (optional)" />
            </div>
            <div className="md:col-span-2">
              <label className="label">Primary text</label>
              <textarea className="field min-h-28" value={form.primaryText} onChange={(e) => setForm({ ...form, primaryText: e.target.value })} required />
            </div>
            <div>
              <label className="label">Headline</label>
              <input className="field" value={form.headline} onChange={(e) => setForm({ ...form, headline: e.target.value })} required />
            </div>
            <div>
              <label className="label">CTA</label>
              <select className="field" value={form.callToAction} onChange={(e) => setForm({ ...form, callToAction: e.target.value })}>
                <option value="LEARN_MORE">LEARN_MORE</option>
                <option value="SIGN_UP">SIGN_UP</option>
                <option value="GET_QUOTE">GET_QUOTE</option>
              </select>
            </div>
          </div>
          <button className="btn-signal" disabled={busy}>{busy ? "Working…" : "Prepare campaign"}</button>
        </div>

        <div className="panel p-5">
          <p className="label">Ad preview</p>
          <div className="mt-3 overflow-hidden rounded-2xl border border-ink/10 bg-white">
            <div
              className="h-44 bg-cover bg-center"
              style={{ backgroundImage: `url(${form.imageUrl || "/hero-grain.svg"})` }}
            />
            <div className="p-4">
              <p className="whitespace-pre-wrap text-sm">{form.primaryText}</p>
              <p className="mt-3 font-display text-lg font-bold">{form.headline}</p>
              <p className="text-sm text-ink-mute">{form.description}</p>
            </div>
          </div>
          {plan ? (
            <div className="mt-4 rounded-xl bg-mist/70 p-4 text-sm">
              <p className="font-semibold">Prepared plan ready</p>
              <p className="mt-1 text-ink-mute">Landing: {String(plan.landingPageUrl || "")}</p>
              <button type="button" className="btn-primary mt-3" onClick={approve} disabled={busy}>
                Approve &amp; create on Meta (PAUSED)
              </button>
            </div>
          ) : null}
          {result ? (
            <div className="mt-4 rounded-xl border border-signal/30 bg-signal/10 p-4 text-sm">
              <p className="font-semibold text-signal-dim">Created on Meta</p>
              <p className="mt-1">Campaign: {String(result.metaCampaignId || "—")}</p>
              <p>Landing: {String(result.landingPageUrl || "")}</p>
              <p className="mt-2 text-xs text-ink-mute">API: {apiBase()}</p>
            </div>
          ) : null}
        </div>
      </form>
    </div>
  );
}
