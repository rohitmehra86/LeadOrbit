"use client";

import { Suspense, useMemo } from "react";
import { AppShell } from "@/components/AppShell";
import { RequireAuth } from "@/components/RequireAuth";
import { useAuth } from "@/lib/auth";
import { useParams, useRouter, useSearchParams } from "next/navigation";
import { useEffect } from "react";
import { ErrorBanner, LoadingBlock } from "@/components/ui";

/**
 * Meta OAuth return (?step=pick&nonce=) must work like the old Thymeleaf flow:
 * same-tab redirect after Facebook, asset pick via nonce — no JWT gate.
 */
export default function OrgLayout({ children }: { children: React.ReactNode }) {
  return (
    <Suspense fallback={<LoadingBlock label="Loading…" />}>
      <OrgLayoutInner>{children}</OrgLayoutInner>
    </Suspense>
  );
}

function OrgLayoutInner({ children }: { children: React.ReactNode }) {
  const params = useParams<{ orgId: string }>();
  const orgId = params.orgId;
  const search = useSearchParams();
  const { organizations, loading, setOrgId, mfaEnrollmentRequired } = useAuth();
  const router = useRouter();

  const metaOAuthReturn = useMemo(() => {
    const step = search.get("step");
    const nonce = search.get("nonce");
    return step === "pick" && Boolean(nonce);
  }, [search]);

  useEffect(() => {
    if (!loading && orgId) setOrgId(orgId);
  }, [loading, orgId, setOrgId]);

  useEffect(() => {
    if (!loading && mfaEnrollmentRequired && orgId && !window.location.pathname.includes("/settings/security")) {
      router.replace(`/app/${orgId}/settings/security`);
    }
  }, [loading, mfaEnrollmentRequired, orgId, router]);

  // Restore pre-Next Meta callback UX: show picker immediately after OAuth.
  if (metaOAuthReturn) {
    return (
      <div className="min-h-screen bg-orbit">
        <header className="mx-auto flex max-w-6xl items-center justify-between px-6 py-5">
          <p className="text-lg font-semibold tracking-tight">
            Lead<span className="text-electric">Orbit</span>
          </p>
          <p className="text-sm text-slate-mute">Finish Meta connection</p>
        </header>
        <main className="mx-auto max-w-6xl px-6 pb-16">{children}</main>
      </div>
    );
  }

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
