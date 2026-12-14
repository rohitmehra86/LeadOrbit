"use client";

import { useEffect, useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { ErrorBanner, LoadingBlock, PageHeader } from "@/components/ui";

type Plan = {
  code: string;
  name: string;
  priceMonthlyPaise: number;
  maxUsers: number;
  maxLeadsMonth: number;
  maxCampaigns: number;
  maxAiGenerationsMonth: number;
};

export default function BillingPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [data, setData] = useState<{
    subscription: Record<string, unknown>;
    usage: Record<string, unknown>;
    plans: Plan[];
    note?: string;
  } | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [checkoutNote, setCheckoutNote] = useState("");

  useEffect(() => {
    if (!token) return;
    api<typeof data extends null ? never : NonNullable<typeof data>>(
      `/api/v1/orgs/${orgId}/billing`,
      { token },
    )
      .then(setData)
      .catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load billing"));
  }, [orgId, token]);

  async function checkout(planCode: string) {
    setBusy(true);
    setCheckoutNote("");
    setError("");
    try {
      const res = await api<{
        note?: string;
        status: string;
        checkoutUrl?: string;
        provider?: string;
        error?: string;
      }>(`/api/v1/orgs/${orgId}/billing/checkout`, {
        method: "POST",
        token,
        body: { planCode, billingCycle: "monthly" },
      });
      setCheckoutNote(
        [
          res.note || `Status: ${res.status}`,
          res.provider ? `Provider: ${res.provider}` : "",
          res.checkoutUrl ? `Checkout: ${res.checkoutUrl}` : "",
        ]
          .filter(Boolean)
          .join(" · "),
      );
      if (res.checkoutUrl && res.provider === "stripe") {
        window.location.href = res.checkoutUrl;
        return;
      }
      const refreshed = await api<NonNullable<typeof data>>(`/api/v1/orgs/${orgId}/billing`, {
        token,
      });
      setData(refreshed);
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Checkout failed");
    } finally {
      setBusy(false);
    }
  }

  if (!data && !error) return <LoadingBlock label="Loading billing…" />;

  const usage = (data?.usage || {}) as {
    users?: number;
    leads?: number;
    campaigns?: number;
    aiGenerationsThisMonth?: number;
    limits?: Record<string, number>;
  };

  return (
    <div>
      <PageHeader
        title="Billing & plans"
        subtitle="Commercial subscriptions with usage limits. Checkout stays pending until a payment provider webhook confirms."
      />
      {error ? <ErrorBanner message={error} /> : null}
      {checkoutNote ? (
        <div className="mb-4 rounded-xl border border-signal/30 bg-signal/10 px-4 py-3 text-sm">
          {checkoutNote}
        </div>
      ) : null}

      <div className="panel mb-6 p-5">
        <h2 className="font-display text-xl font-semibold">Current subscription</h2>
        <p className="mt-2 text-sm">
          Plan: <strong>{String(data?.subscription?.planName || data?.subscription?.planCode || "—")}</strong>
          {" · "}
          Status: <strong>{String(data?.subscription?.status || "—")}</strong>
        </p>
        <p className="mt-3 text-sm text-ink-mute">{data?.note}</p>
        <dl className="mt-4 grid grid-cols-2 gap-x-4 gap-y-2 text-sm sm:grid-cols-4">
          <div>
            <dt className="label">Users</dt>
            <dd>
              {usage.users}/{usage.limits?.maxUsers}
            </dd>
          </div>
          <div>
            <dt className="label">Leads</dt>
            <dd>
              {usage.leads}/{usage.limits?.maxLeadsMonth}
            </dd>
          </div>
          <div>
            <dt className="label">Campaigns</dt>
            <dd>
              {usage.campaigns}/{usage.limits?.maxCampaigns}
            </dd>
          </div>
          <div>
            <dt className="label">AI gens (month)</dt>
            <dd>
              {usage.aiGenerationsThisMonth}/{usage.limits?.maxAiGenerationsMonth}
            </dd>
          </div>
        </dl>
      </div>

      <div className="grid gap-4 md:grid-cols-3">
        {(data?.plans || []).map((plan) => (
          <div key={plan.code} className="panel flex flex-col p-5">
            <h3 className="font-display text-lg font-semibold">{plan.name}</h3>
            <p className="mt-2 text-2xl font-bold">
              {plan.priceMonthlyPaise === 0
                ? "Free"
                : `₹${(plan.priceMonthlyPaise / 100).toLocaleString("en-IN")}/mo`}
            </p>
            <ul className="mt-4 flex-1 space-y-1 text-sm text-ink-mute">
              <li>{plan.maxUsers} users</li>
              <li>{plan.maxLeadsMonth} leads / month</li>
              <li>{plan.maxCampaigns} campaigns</li>
              <li>{plan.maxAiGenerationsMonth} AI generations / month</li>
            </ul>
            <button
              className="btn-signal mt-4"
              disabled={busy || plan.code === "starter"}
              onClick={() => checkout(plan.code)}
            >
              {plan.code === "starter" ? "Current trial base" : "Start checkout"}
            </button>
          </div>
        ))}
      </div>
    </div>
  );
}
