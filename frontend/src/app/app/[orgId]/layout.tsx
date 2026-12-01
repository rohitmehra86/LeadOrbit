"use client";

import { AppShell } from "@/components/AppShell";
import { RequireAuth } from "@/components/RequireAuth";
import { useAuth } from "@/lib/auth";
import { useParams, useRouter } from "next/navigation";
import { useEffect } from "react";
import { ErrorBanner, LoadingBlock } from "@/components/ui";

export default function OrgLayout({ children }: { children: React.ReactNode }) {
  const params = useParams<{ orgId: string }>();
  const orgId = params.orgId;
  const { organizations, loading, setOrgId } = useAuth();
  const router = useRouter();

  useEffect(() => {
    if (!loading && orgId) setOrgId(orgId);
  }, [loading, orgId, setOrgId]);

  const allowed = organizations.some((o) => o.orgId === orgId);

  return (
    <RequireAuth>
      {loading ? (
        <LoadingBlock />
      ) : !allowed ? (
        <div className="min-h-screen bg-orbit p-8">
          <ErrorBanner message="You are not a member of this organization." />
          <button className="btn-primary" onClick={() => router.push("/onboarding")}>
            Create or switch organization
          </button>
        </div>
      ) : (
        <AppShell orgId={orgId}>{children}</AppShell>
      )}
    </RequireAuth>
  );
}
