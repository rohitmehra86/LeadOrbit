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
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [recovery, setRecovery] = useState(false);

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    const fd = new FormData(e.currentTarget);
    try {
      const value = String(fd.get("code"));
      await completeMfa(challengeId, recovery ? "" : value, recovery ? value : undefined);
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
    <AuthLayout
      title="Two-step verification"
      subtitle={recovery ? "Enter one unused recovery code." : "Enter the 6-digit code from your authenticator app."}
    >
      {error ? <ErrorBanner message={error} /> : null}
      <form onSubmit={onSubmit} className="space-y-4">
        <div>
          <label className="label">{recovery ? "Recovery code" : "Authentication code"}</label>
          <input
            className="field"
            name="code"
            inputMode={recovery ? "text" : "numeric"}
            pattern={recovery ? undefined : "[0-9]{6}"}
            required
          />
        </div>
        <button className="btn-signal w-full" disabled={busy}>
          {busy ? "Verifying…" : "Verify"}
        </button>
      </form>
      <button className="btn-ghost mt-3 w-full" type="button" onClick={() => setRecovery((v) => !v)}>
        {recovery ? "Use authenticator code" : "Use a recovery code"}
      </button>
    </AuthLayout>
  );
}
