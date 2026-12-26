"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { FormEvent, Suspense, useEffect, useState } from "react";
import { useAuth } from "@/lib/auth";
import { api, ApiError } from "@/lib/api";
import { ErrorBanner, LoadingBlock } from "@/components/ui";
import { AuthLayout } from "@/components/auth/AuthLayout";
import { PasswordInput } from "@/components/auth/PasswordInput";
import { safeRedirect } from "@/lib/safeRedirect";

export default function LoginPage() {
  return (
    <Suspense fallback={<LoadingBlock label="Loading sign-in…" />}>
      <LoginForm />
    </Suspense>
  );
}

function LoginForm() {
  const { login, orgId } = useAuth();
  const router = useRouter();
  const search = useSearchParams();
  const [error, setError] = useState(search.get("error") || "");
  const [busy, setBusy] = useState(false);
  const [google, setGoogle] = useState(false);
  const next = search.get("next");

  useEffect(() => {
    api<{ google: boolean }>("/api/v1/auth/providers")
      .then((r) => setGoogle(Boolean(r.google)))
      .catch(() => setGoogle(false));
  }, []);

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    const fd = new FormData(e.currentTarget);
    try {
      const result = await login(String(fd.get("email")), String(fd.get("password")));
      if (result.mfaRequired && result.challengeId) {
        router.push(`/mfa?challengeId=${encodeURIComponent(result.challengeId)}&next=${encodeURIComponent(safeRedirect(next, "/onboarding"))}`);
        return;
      }
      const nextOrg = localStorage.getItem("lo_org") || orgId;
      if (result.mfaEnrollmentRequired && nextOrg) {
        router.push(`/app/${nextOrg}/settings/security`);
        return;
      }
      if (next) {
        router.push(safeRedirect(next, "/onboarding"));
        return;
      }
      router.push(nextOrg ? `/app/${nextOrg}/dashboard` : "/onboarding");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Sign-in failed");
    } finally {
      setBusy(false);
    }
  }

  async function googleStart() {
    try {
      const { getSupabaseBrowserClient } = await import("@/lib/supabaseAuth");
      const supabase = await getSupabaseBrowserClient();
      if (supabase) {
        const { error } = await supabase.auth.signInWithOAuth({
          provider: "google",
          options: { redirectTo: `${window.location.origin}/auth/callback` },
        });
        if (error) throw new Error("google");
        return;
      }
      const res = await api<{ url: string }>("/api/v1/auth/google/start");
      window.location.href = res.url;
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Google sign-in is unavailable");
    }
  }

  return (
    <AuthLayout
      title="Welcome back"
      subtitle="Sign in to your LeadOrbit workspace."
      headerAction={
        <>
          New here?{" "}
          <Link className="font-semibold text-electric" href="/signup">
            Create an account
          </Link>
        </>
      }
    >
      {error ? <ErrorBanner message={error} /> : null}
      <form onSubmit={onSubmit} className="space-y-4">
        <div>
          <label className="label">Email</label>
          <input className="field" name="email" type="email" required autoComplete="email" />
        </div>
        <div>
          <label className="label">Password</label>
          <PasswordInput name="password" required autoComplete="current-password" />
        </div>
        <button className="btn-signal w-full" disabled={busy}>
          {busy ? "Signing in…" : "Sign in"}
        </button>
      </form>
      {google ? (
        <button className="btn-ghost mt-3 w-full" type="button" onClick={() => void googleStart()}>
          Continue with Google
        </button>
      ) : null}
      <p className="mt-4 text-center text-sm text-slate-mute">
        <Link className="font-semibold text-electric" href="/forgot-password">
          Forgot password
        </Link>
      </p>
    </AuthLayout>
  );
}
