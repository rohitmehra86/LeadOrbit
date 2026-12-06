"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { api, ApiError, apiBase } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { ErrorBanner, LoadingBlock, PageHeader } from "@/components/ui";

export default function SettingsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token, user } = useAuth();
  const [settings, setSettings] = useState<Record<string, unknown> | null>(null);
  const [error, setError] = useState("");

  useEffect(() => {
    if (!token) return;
    api<Record<string, unknown>>(`/api/v1/orgs/${orgId}/settings`, { token })
      .then(setSettings)
      .catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load settings"));
  }, [orgId, token]);

  return (
    <div>
      <PageHeader
        title="Organization settings"
        subtitle="Tenant identity, role, API base, and Meta connection shortcuts."
      />
      {error ? <ErrorBanner message={error} /> : null}
      {!settings ? (
        <LoadingBlock />
      ) : (
        <div className="grid gap-4 lg:grid-cols-2">
          <div className="panel space-y-3 p-5 text-sm">
            <p><span className="label">Signed in as</span>{user?.fullName} ({user?.email})</p>
            <p><span className="label">Organization ID</span><code className="text-xs">{orgId}</code></p>
            <p><span className="label">Your role</span>{String(settings.role)}</p>
            <p><span className="label">API base</span><code className="text-xs">{apiBase()}</code></p>
          </div>
          <div className="panel space-y-3 p-5">
            <h2 className="font-display text-xl font-semibold">Shortcuts</h2>
            <Link className="btn-ghost w-full" href={`/app/${orgId}/settings/ai`}>AI Providers (BYOK)</Link>
            <Link className="btn-ghost w-full" href={`/app/${orgId}/meta`}>Meta connection</Link>
            <Link className="btn-ghost w-full" href={`/app/${orgId}/team`}>Team & roles</Link>
            <Link className="btn-ghost w-full" href="/onboarding">Create another organization</Link>
          </div>
        </div>
      )}
    </div>
  );
}
