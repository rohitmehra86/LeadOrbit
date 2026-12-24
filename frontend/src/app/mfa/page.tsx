"use client";

import { FormEvent, Suspense, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { useAuth } from "@/lib/auth";
import { ApiError } from "@/lib/api";
import { AuthLayout } from "@/components/auth/AuthLayout";
import { ErrorBanner, LoadingBlock } from "@/components/ui";
import { safeRedirect } from "@/lib/safeRedirect";

export default function MfaPage() {
  return (
    <Suspense fallback={<LoadingBlock label="Loading…" />}>
      <MfaForm />
    </Suspense>
  );
}

function MfaForm() {
  const { completeMfa, orgId } = useAuth();
  const search = useSearchParams();
  const router = useRouter();
  const challengeId = search.get("challengeId") || "";
  const next = search.get("next");
  const [error, setError] = useState(challengeId ? "" : "Missing verification challenge");
  const [busy, setBusy] = useState(false);

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    const fd = new FormData(e.currentTarget);
    try {
      await completeMfa(challengeId, String(fd.get("code")));
      if (next) {
        router.push(safeRedirect(next));
        return;
      }
      const nextOrg = localStorage.getItem("lo_org") || orgId;
      router.push(nextOrg ? `/app/${nextOrg}/dashboard` : "/onboarding");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Verification failed");
    } finally {
      setBusy(false);
    }
  }

  return (
    <AuthLayout title="Two-step verification" subtitle="Enter the 6-digit code from your authenticator app.">
      {error ? <ErrorBanner message={error} /> : null}
      <form onSubmit={onSubmit} className="space-y-4">
        <div>
          <label className="label">Authentication code</label>
          <input className="field" name="code" inputMode="numeric" pattern="[0-9]{6}" required />
        </div>
        <button className="btn-signal w-full" disabled={busy || !challengeId}>
          {busy ? "Verifying…" : "Verify"}
        </button>
      </form>
    </AuthLayout>
  );
}
