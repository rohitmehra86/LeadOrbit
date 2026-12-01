"use client";

import { useEffect, useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Dashboard } from "@/lib/types";
import { ErrorBanner, LoadingBlock, PageHeader, Stat } from "@/components/ui";

export default function ReportsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [data, setData] = useState<Dashboard | null>(null);
  const [error, setError] = useState("");

  useEffect(() => {
    if (!token) return;
    api<Dashboard>(`/api/v1/orgs/${orgId}/dashboard`, { token })
      .then(setData)
      .catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load reports"));
  }, [orgId, token]);

  if (error) return <ErrorBanner message={error} />;
  if (!data) return <LoadingBlock />;

  const won = data.pipeline.won || 0;
  const lost = data.pipeline.lost || 0;
  const closed = won + lost;
  const winRate = closed > 0 ? `${Math.round((won / closed) * 100)}%` : "n/a";

  return (
    <div>
      <PageHeader
        title="Reports and analytics"
        subtitle="Counts derived from persisted leads and launch plans. Advertising spend and CPL require Meta Insights credentials — not fabricated."
      />
      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <Stat label="Leads generated" value={data.leadCount} />
        <Stat label="Campaigns launched" value={data.campaignCount} />
        <Stat label="Won deals" value={won} />
        <Stat label="Win rate (closed only)" value={winRate} hint={closed === 0 ? "No closed leads yet" : undefined} />
      </div>
      <div className="panel mt-6 p-5 text-sm text-ink-mute">
        <p className="font-semibold text-ink">Meta spend / CPL</p>
        <p className="mt-2">
          Not shown until Meta Insights sync is configured for this org. Placeholder metrics are intentionally omitted.
        </p>
      </div>
    </div>
  );
}
