"use client";

import Link from "next/link";
import { FormEvent, Suspense, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { KeyRound, ShieldCheck } from "lucide-react";
import { useAuth } from "@/lib/auth";
import { ApiError } from "@/lib/api";
import { AuthLayout } from "@/components/auth/AuthLayout";
import { ErrorBanner } from "@/components/ui";
import { SessionCheckScreen } from "@/components/auth/SessionCheckScreen";
import { resolveWorkspacePath, safeRedirect } from "@/lib/safeRedirect";

export default function MfaPage() {
  return (
    <Suspense fallback={<SessionCheckScreen label="Loading verification…" />}>
      <MfaForm />
    </Suspense>
  );
}

function MfaForm() {
  const { completeMfa, organizations, orgId } = useAuth();
  const search = useSearchParams();
  const router = useRouter();
  const challengeId = search.get("challengeId") || "";
  const rawNext = search.get("next");
  const safeNext = rawNext ? safeRedirect(rawNext, "") : "";
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [recovery, setRecovery] = useState(false);

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const fd = new FormData(e.currentTarget);
    const value = String(fd.get("code") || "").trim();
    if (!value) {
      setError(recovery ? "Enter one unused recovery code." : "Enter your 6-digit authenticator code.");
      return;
    }
    setBusy(true);
    setError("");
    try {
      await completeMfa(challengeId, recovery ? "" : value, recovery ? value : undefined);
      if (safeNext) {
        router.replace(safeNext);
        return;
      }
      const nextOrg = localStorage.getItem("lo_org") || orgId;
      router.replace(resolveWorkspacePath(organizations, nextOrg));
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Verification failed. Check your code and try again.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <AuthLayout
      title="Two-step verification"
      subtitle={
        recovery
          ? "Enter one unused single-use recovery code from your saved backup list."
          : "Enter the 6-digit code from your authenticator app to finish signing in."
      }
      footer={
        <Link href="/login" className="font-semibold text-electric hover:text-electric-dim">
          Return to sign in
        </Link>
      }
    >
      {error ? <ErrorBanner message={error} /> : null}
      <form onSubmit={onSubmit} className="space-y-4" noValidate>
        <div>
          <label className="label" htmlFor="mfa-code">
            {recovery ? "Recovery code" : "6-digit authentication code"}
          </label>
          <input
            id="mfa-code"
            className={
              recovery
                ? "field font-mono uppercase tracking-wider"
                : "field text-center font-mono text-lg tracking-[0.35em]"
            }
            name="code"
            inputMode={recovery ? "text" : "numeric"}
            autoComplete="one-time-code"
            placeholder={recovery ? "XXXX-XXXX" : "000000"}
            maxLength={recovery ? 32 : 6}
            required
            autoFocus
          />
        </div>
        <button className="btn-signal h-11 w-full" disabled={busy}>
          <ShieldCheck className="size-4" aria-hidden />
          {busy ? "Verifying…" : "Verify and continue"}
        </button>
      </form>
      <button
        className="btn-ghost mt-3 h-10 w-full text-xs"
        type="button"
        onClick={() => {
          setError("");
          setRecovery((v) => !v);
        }}
      >
        <KeyRound className="size-3.5" aria-hidden />
        {recovery ? "Use 6-digit authenticator code instead" : "Lost your device? Use a recovery code"}
      </button>
    </AuthLayout>
  );
}
