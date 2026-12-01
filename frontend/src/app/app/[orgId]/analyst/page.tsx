"use client";

import { useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { ErrorBanner, PageHeader } from "@/components/ui";

export default function MarketingAnalystPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<{
    report?: Record<string, unknown>;
    facts?: Record<string, unknown>;
    source?: string;
  } | null>(null);

  async function run() {
    setBusy(true);
    setError("");
    try {
      const res = await api<NonNullable<typeof result>>(
        `/api/v1/orgs/${orgId}/ai/marketing-analyst`,
        { method: "POST", token, body: {} },
      );
      setResult(res);
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Analyst failed");
    } finally {
      setBusy(false);
    }
  }

  const report = result?.report || {};

  return (
    <div>
      <PageHeader
        title="AI Marketing Analyst"
        subtitle="Uses CRM/local campaign counts. Meta Insights are labeled unavailable until synced — never fabricated."
      />
      {error ? <ErrorBanner message={error} /> : null}
      <button className="btn-signal" onClick={run} disabled={busy}>
        {busy ? "Analyzing…" : "Generate performance summary"}
      </button>
      {result ? (
        <div className="panel mt-6 space-y-3 p-5">
          <p className="text-sm text-ink-mute">Source: {result.source}</p>
          <pre className="overflow-auto rounded-xl bg-ink/5 p-3 text-xs">
            {JSON.stringify(result.facts, null, 2)}
          </pre>
          {Object.entries(report).map(([k, v]) => (
            <div key={k}>
              <h3 className="label">{k}</h3>
              {Array.isArray(v) ? (
                <ul className="list-disc pl-5 text-sm">
                  {v.map((x, i) => (
                    <li key={i}>{String(x)}</li>
                  ))}
                </ul>
              ) : (
                <p className="text-sm">{String(v)}</p>
              )}
            </div>
          ))}
        </div>
      ) : null}
    </div>
  );
}
