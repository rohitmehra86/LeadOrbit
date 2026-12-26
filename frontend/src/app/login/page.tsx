"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { FormEvent, Suspense, useEffect, useState } from "react";
import { ArrowRight, CheckCircle2, ShieldCheck } from "lucide-react";
import { useAuth } from "@/lib/auth";
import { api, ApiError } from "@/lib/api";
import { ErrorBanner } from "@/components/ui";
import { AuthLayout } from "@/components/auth/AuthLayout";
import { PasswordInput } from "@/components/auth/PasswordInput";
import { RedirectIfAuthenticated } from "@/components/auth/RedirectIfAuthenticated";
import { SessionCheckScreen } from "@/components/auth/SessionCheckScreen";
import { resolveWorkspacePath, safeRedirect } from "@/lib/safeRedirect";

export default function LoginPage() {
  return (
    <Suspense fallback={<SessionCheckScreen label="Loading sign-in…" />}>
      <LoginForm />
    </Suspense>
  );
}

function GoogleMark() {
  return (
    <svg className="size-4 shrink-0" viewBox="0 0 24 24" aria-hidden>
      <path
        fill="#4285F4"
        d="M21.8 12.2c0-.7-.1-1.4-.2-2H12v3.8h5.5c-.2 1.2-1 2.3-2.1 3v2.5h3.4c2-1.8 3-4.5 3-7.3z"
      />
      <path
        fill="#34A853"
        d="M12 22c2.8 0 5.1-.9 6.8-2.5l-3.4-2.5c-.9.6-2.1 1-3.4 1-2.6 0-4.9-1.8-5.7-4.2H2.8v2.6C4.5 19.8 8 22 12 22z"
      />
      <path
        fill="#FBBC05"
        d="M6.3 13.8c-.2-.6-.3-1.2-.3-1.8s.1-1.2.3-1.8V7.6H2.8C2.1 9 1.7 10.5 1.7 12s.4 3 1.1 4.4l3.5-2.6z"
      />
      <path
        fill="#EA4335"
        d="M12 6c1.5 0 2.9.5 3.9 1.5l2.9-2.9C17.1 3 14.8 2 12 2 8 2 4.5 4.2 2.8 7.6l3.5 2.6C7.1 7.8 9.4 6 12 6z"
      />
    </svg>
  );
}

function LoginForm() {
  const { login } = useAuth();
  const router = useRouter();
  const search = useSearchParams();
  const rawNext = search.get("next") || search.get("redirect") || search.get("returnTo");
  const safeNext = rawNext ? safeRedirect(rawNext, "") : "";
  const [error, setError] = useState(search.get("error") || "");
  const [notice] = useState(search.get("notice") || "");
  const [busy, setBusy] = useState(false);
  const [googleBusy, setGoogleBusy] = useState(false);
  const [google, setGoogle] = useState(false);

  useEffect(() => {
    api<{ google: boolean }>("/api/v1/auth/providers")
      .then((r) => setGoogle(Boolean(r.google)))
      .catch(() => setGoogle(false));
  }, []);

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const fd = new FormData(e.currentTarget);
    const email = String(fd.get("email") || "").trim();
    const password = String(fd.get("password") || "");
    if (!email || !email.includes("@")) {
      setError("Enter a valid work email address.");
      return;
    }
    if (!password) {
      setError("Enter your password.");
      return;
    }
    setBusy(true);
    setError("");
    try {
      const result = await login(email, password);
      if (result.mfaRequired && result.challengeId) {
        const nextQuery = safeNext ? `&next=${encodeURIComponent(safeNext)}` : "";
        router.replace(`/mfa?challengeId=${encodeURIComponent(result.challengeId)}${nextQuery}`);
        return;
      }
      const targetOrg = result.organizations?.[0]?.orgId || localStorage.getItem("lo_org");
      if (result.mfaEnrollmentRequired && targetOrg) {
        router.replace(`/app/${targetOrg}/settings/security`);
        return;
      }
      if (safeNext) {
        router.replace(safeNext);
        return;
      }
      router.replace(resolveWorkspacePath(result.organizations || [], localStorage.getItem("lo_org")));
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Invalid email or password.");
    } finally {
      setBusy(false);
    }
  }

  async function googleStart() {
    setGoogleBusy(true);
    setError("");
    try {
      const { getSupabaseBrowserClient } = await import("@/lib/supabaseAuth");
      const supabase = await getSupabaseBrowserClient();
      if (supabase) {
        const callbackUrl = safeNext
          ? `${window.location.origin}/auth/callback?next=${encodeURIComponent(safeNext)}`
          : `${window.location.origin}/auth/callback`;
        const { error: oauthErr } = await supabase.auth.signInWithOAuth({
          provider: "google",
          options: { redirectTo: callbackUrl },
        });
        if (oauthErr) throw new Error("google");
        return;
      }
      const res = await api<{ url: string }>("/api/v1/auth/google/start");
      window.location.href = res.url;
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Google sign-in is unavailable.");
      setGoogleBusy(false);
    }
  }

  return (
    <RedirectIfAuthenticated next={safeNext || null}>
      <AuthLayout
        title="Sign in to LeadOrbit"
        subtitle="Enter your work credentials to access your organization workspace."
        headerAction={
          <>
            New to LeadOrbit?{" "}
            <Link className="font-semibold text-electric hover:text-electric-dim" href="/signup">
              Create an account
            </Link>
          </>
        }
        footer={
          <p className="inline-flex items-center justify-center gap-1.5 text-xs text-slate-mute">
            <ShieldCheck className="size-3.5 text-electric" aria-hidden />
            Protected by HttpOnly sessions, RBAC &amp; two-step verification
          </p>
        }
      >
        {notice ? (
          <div
            role="status"
            className="mb-4 flex items-start gap-2.5 rounded-lg border border-success/25 bg-success-soft px-3.5 py-3 text-sm text-success"
          >
            <CheckCircle2 className="mt-0.5 size-4 shrink-0" aria-hidden />
            <span>{notice}</span>
          </div>
        ) : null}
        {error ? <ErrorBanner message={error} /> : null}

        <form onSubmit={onSubmit} className="space-y-4" noValidate>
          <div>
            <label className="label" htmlFor="login-email">
              Work email
            </label>
            <input
              id="login-email"
              className="field"
              name="email"
              type="email"
              placeholder="name@company.com"
              required
              autoComplete="email"
              autoFocus
            />
          </div>

          <div>
            <div className="mb-1.5 flex items-center justify-between gap-2">
              <label className="label mb-0" htmlFor="login-password">
                Password
              </label>
              <Link
                className="text-xs font-semibold text-electric hover:text-electric-dim"
                href="/forgot-password"
              >
                Forgot password?
              </Link>
            </div>
            <PasswordInput
              id="login-password"
              name="password"
              placeholder="Enter your password"
              required
              autoComplete="current-password"
            />
          </div>

          <button className="btn-signal h-11 w-full text-sm" disabled={busy || googleBusy}>
            {busy ? (
              <>
                <span
                  aria-hidden
                  className="inline-block h-4 w-4 animate-spin rounded-full border-2 border-white/40 border-t-white"
                />
                Signing in…
              </>
            ) : (
              <>
                Sign in to workspace
                <ArrowRight className="size-4" aria-hidden />
              </>
            )}
          </button>
        </form>

        {google ? (
          <>
            <div className="my-5 flex items-center gap-3 text-xs text-slate-mute">
              <span className="h-px flex-1 bg-slate-line" />
              <span>or continue with SSO</span>
              <span className="h-px flex-1 bg-slate-line" />
            </div>
            <button
              className="btn-ghost h-11 w-full"
              type="button"
              disabled={busy || googleBusy}
              onClick={() => void googleStart()}
            >
              <GoogleMark />
              {googleBusy ? "Redirecting to Google…" : "Continue with Google"}
            </button>
          </>
        ) : null}
      </AuthLayout>
    </RedirectIfAuthenticated>
  );
}
