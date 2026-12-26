"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { FormEvent, useEffect, useState } from "react";
import { Building2, CheckCircle2, Mail } from "lucide-react";
import { useAuth } from "@/lib/auth";
import { api, ApiError } from "@/lib/api";
import { ErrorBanner } from "@/components/ui";
import { AuthLayout } from "@/components/auth/AuthLayout";
import { PasswordInput } from "@/components/auth/PasswordInput";
import { OAuthButtons, type AuthProviderFlags } from "@/components/auth/OAuthButtons";
import { RedirectIfAuthenticated } from "@/components/auth/RedirectIfAuthenticated";
import { resolveWorkspacePath, safeRedirect } from "@/lib/safeRedirect";
import { extractSsoDomain } from "@/lib/ssoDomain";

export function LoginForm({
  initialProviders,
}: {
  initialProviders?: AuthProviderFlags;
}) {
  const { login } = useAuth();
  const router = useRouter();
  const search = useSearchParams();
  const rawNext = search.get("next") || search.get("redirect") || search.get("returnTo");
  const safeNext = rawNext ? safeRedirect(rawNext, "") : "";
  const [error, setError] = useState(search.get("error") || "");
  const [notice] = useState(search.get("notice") || "");
  const [busy, setBusy] = useState(false);
  const [oauthBusy, setOauthBusy] = useState<"facebook" | "google" | "sso" | null>(null);
  const [ssoMode, setSsoMode] = useState(false);
  const [ssoInput, setSsoInput] = useState("");
  const [providers, setProviders] = useState<AuthProviderFlags>(
    initialProviders ?? { google: false, facebook: false, sso: false },
  );

  useEffect(() => {
    if (initialProviders) return;
    api<Partial<AuthProviderFlags>>("/api/v1/auth/providers")
      .then((r) =>
        setProviders({
          google: Boolean(r.google),
          facebook: Boolean(r.facebook),
          sso: Boolean(r.sso),
        }),
      )
      .catch(() => setProviders({ google: false, facebook: false, sso: false }));
  }, [initialProviders]);

  function callbackRedirectUrl(): string {
    return safeNext
      ? `${window.location.origin}/auth/callback?next=${encodeURIComponent(safeNext)}`
      : `${window.location.origin}/auth/callback`;
  }

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const fd = new FormData(e.currentTarget);
    const email = String(fd.get("email") || "").trim();
    const password = String(fd.get("password") || "");
    if (!email || !email.includes("@")) {
      setError("Enter a valid email address.");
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

  async function startOAuth(provider: "google" | "facebook") {
    setOauthBusy(provider);
    setError("");
    try {
      const { getSupabaseBrowserClient } = await import("@/lib/supabaseAuth");
      const supabase = await getSupabaseBrowserClient();
      if (supabase) {
        const { error: oauthErr } = await supabase.auth.signInWithOAuth({
          provider,
          options: { redirectTo: callbackRedirectUrl() },
        });
        if (oauthErr) throw new Error(provider);
        return;
      }
      if (provider === "google") {
        const res = await api<{ url: string }>("/api/v1/auth/google/start");
        window.location.href = res.url;
        return;
      }
      throw new Error("unavailable");
    } catch (err) {
      const label = provider === "google" ? "Google" : "Facebook";
      setError(
        err instanceof ApiError
          ? err.message
          : `${label} sign-in is currently unavailable.`,
      );
      setOauthBusy(null);
    }
  }

  async function onSsoSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const domain = extractSsoDomain(ssoInput);
    if (!domain) {
      setError("Enter a valid company email or domain (for example, company.com).");
      return;
    }
    setOauthBusy("sso");
    setError("");
    try {
      const { getSupabaseBrowserClient } = await import("@/lib/supabaseAuth");
      const supabase = await getSupabaseBrowserClient();
      if (!supabase) {
        throw new Error("unavailable");
      }
      const { data, error: ssoErr } = await supabase.auth.signInWithSSO({
        domain,
        options: { redirectTo: callbackRedirectUrl() },
      });
      if (ssoErr || !data?.url) {
        throw new Error("sso_not_configured");
      }
      window.location.href = data.url;
    } catch (err) {
      setError(
        err instanceof ApiError
          ? err.message
          : "Enterprise SSO is not configured for that domain. Contact your workspace administrator.",
      );
      setOauthBusy(null);
    }
  }

  const hasAnyProvider = providers.facebook || providers.google || providers.sso;

  return (
    <RedirectIfAuthenticated next={safeNext || null}>
      <AuthLayout
        title="Sign in to your account"
        footer={
          <>
            Don&apos;t have an account?{" "}
            <Link className="font-semibold text-electric hover:text-electric-dim" href="/signup">
              Create an account
            </Link>
          </>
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

        {hasAnyProvider ? (
          <>
            <OAuthButtons
              providers={providers}
              busyProvider={oauthBusy}
              disabled={busy}
              ssoActive={ssoMode}
              onFacebook={() => void startOAuth("facebook")}
              onGoogle={() => void startOAuth("google")}
              onSso={() => {
                setError("");
                setSsoMode((v) => !v);
              }}
            />
            <div className="my-5 flex items-center gap-3 text-xs text-slate-mute">
              <span className="h-px flex-1 bg-slate-line" />
              <span>{ssoMode ? "enterprise sso" : "or"}</span>
              <span className="h-px flex-1 bg-slate-line" />
            </div>
          </>
        ) : null}

        {ssoMode ? (
          <form onSubmit={onSsoSubmit} className="space-y-4" noValidate>
            <div>
              <label className="sr-only" htmlFor="login-sso-domain">
                Company email or domain
              </label>
              <div className="relative">
                <Building2
                  className="pointer-events-none absolute left-3.5 top-1/2 size-4 -translate-y-1/2 text-slate-mute"
                  aria-hidden
                />
                <input
                  id="login-sso-domain"
                  className="field h-11 pl-10"
                  name="ssoDomain"
                  type="text"
                  value={ssoInput}
                  onChange={(e) => setSsoInput(e.target.value)}
                  placeholder="Enter your company email or domain, e.g. company.com"
                  autoComplete="organization"
                  autoFocus
                  required
                />
              </div>
            </div>

            <button
              type="submit"
              className="btn-signal h-11 w-full text-sm font-semibold"
              disabled={oauthBusy === "sso"}
            >
              {oauthBusy === "sso" ? "Redirecting to SSO…" : "Continue with SSO"}
            </button>

            <div className="text-center">
              <button
                type="button"
                className="text-xs font-semibold text-electric hover:text-electric-dim"
                onClick={() => {
                  setError("");
                  setSsoMode(false);
                }}
              >
                Back to email &amp; password
              </button>
            </div>
          </form>
        ) : (
          <form onSubmit={onSubmit} className="space-y-3.5" noValidate>
            <div>
              <label className="sr-only" htmlFor="login-email">
                Email address
              </label>
              <div className="relative">
                <Mail
                  className="pointer-events-none absolute left-3.5 top-1/2 size-4 -translate-y-1/2 text-slate-mute"
                  aria-hidden
                />
                <input
                  id="login-email"
                  className="field h-11 pl-10"
                  name="email"
                  type="email"
                  placeholder="Enter your email"
                  required
                  autoComplete="email"
                  autoFocus
                />
              </div>
            </div>

            <div>
              <label className="sr-only" htmlFor="login-password">
                Password
              </label>
              <PasswordInput
                id="login-password"
                name="password"
                leadingIcon
                placeholder="Password"
                required
                autoComplete="current-password"
              />
            </div>

            <div className="pt-0.5 text-center">
              <Link
                className="text-sm font-medium text-electric hover:text-electric-dim"
                href="/forgot-password"
              >
                Forgot your password?
              </Link>
            </div>

            <button
              type="submit"
              className="btn-signal h-11 w-full text-sm font-semibold"
              disabled={busy || Boolean(oauthBusy)}
            >
              {busy ? (
                <>
                  <span
                    aria-hidden
                    className="inline-block h-4 w-4 animate-spin rounded-full border-2 border-white/40 border-t-white"
                  />
                  Signing in…
                </>
              ) : (
                "Sign in"
              )}
            </button>
          </form>
        )}
      </AuthLayout>
    </RedirectIfAuthenticated>
  );
}
