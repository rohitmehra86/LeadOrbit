"use client";

import { FormEvent, useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { ErrorBanner, PageHeader } from "@/components/ui";

export default function CampaignCopilotPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<{
    proposalId?: string;
    source?: string;
    note?: string;
    proposal?: Record<string, unknown>;
  } | null>(null);

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    const fd = new FormData(e.currentTarget);
    try {
      const res = await api<NonNullable<typeof result>>(`/api/v1/orgs/${orgId}/ai/campaign-copilot`, {
        method: "POST",
        token,
        body: {
          property: String(fd.get("property")),
          objective: String(fd.get("objective")),
          location: String(fd.get("location")),
          budget: String(fd.get("budget")),
          duration: String(fd.get("duration")),
          segment: String(fd.get("segment")),
          goals: String(fd.get("goals")),
        },
      });
      setResult(res);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Copilot failed");
    } finally {
      setBusy(false);
    }
  }

  const proposal = result?.proposal || {};

  return (
    <div>
      <PageHeader
        title="AI Campaign Copilot"
        subtitle="Property → strategy → creatives. Never auto-publishes to Meta — review and approve in Campaign Builder."
      />
      {error ? <ErrorBanner message={error} /> : null}
      <form onSubmit={onSubmit} className="panel grid gap-3 p-5 md:grid-cols-2">
        <div className="md:col-span-2">
          <label className="label">Property / project</label>
          <input className="field" name="property" required placeholder="Skyline Residences" />
        </div>
        <div>
          <label className="label">Location</label>
          <input className="field" name="location" required defaultValue="Rajpura" />
        </div>
        <div>
          <label className="label">Budget</label>
          <input className="field" name="budget" defaultValue="₹50,000 / 14 days" />
        </div>
        <div>
          <label className="label">Duration</label>
          <input className="field" name="duration" defaultValue="14 days" />
        </div>
        <div>
          <label className="label">Objective</label>
          <select className="field" name="objective" defaultValue="lead_generation">
            <option value="lead_generation">Lead generation</option>
            <option value="traffic">Traffic</option>
            <option value="awareness">Awareness</option>
          </select>
        </div>
        <div className="md:col-span-2">
          <label className="label">Segment / goals</label>
          <input className="field" name="segment" defaultValue="Home seekers within 25km" />
          <input className="field mt-2" name="goals" defaultValue="Qualified website leads + site visits" />
        </div>
        <button className="btn-signal md:col-span-2 md:w-fit" disabled={busy}>
          {busy ? "Generating…" : "Generate campaign proposal"}
        </button>
      </form>

      {result ? (
        <div className="panel mt-6 space-y-4 p-5">
          <p className="text-sm text-ink-mute">
            Source: {result.source} · {result.note}
          </p>
          {Object.entries(proposal).map(([key, value]) => (
            <div key={key}>
              <h3 className="label">{key}</h3>
              {Array.isArray(value) ? (
                <ul className="mt-1 list-disc space-y-1 pl-5 text-sm">
                  {value.map((v, i) => (
                    <li key={i}>{String(v)}</li>
                  ))}
                </ul>
              ) : (
                <p className="text-sm">{String(value)}</p>
              )}
            </div>
          ))}
        </div>
      ) : null}
    </div>
  );
}
