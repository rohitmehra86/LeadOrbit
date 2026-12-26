"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { FormEvent, useEffect, useState } from "react";
import { Building2, CheckCircle2, Mail, User } from "lucide-react";
import { useAuth } from "@/lib/auth";
import { api, ApiError } from "@/lib/api";
import { ErrorBanner } from "@/components/ui";
import { AuthLayout } from "@/components/auth/AuthLayout";
import { PasswordInput } from "@/components/auth/PasswordInput";
import { PasswordStrengthMeter } from "@/components/auth/PasswordStrengthMeter";
import { OAuthButtons, type AuthProviderFlags } from "@/components/auth/OAuthButtons";
import { RedirectIfAuthenticated } from "@/components/auth/RedirectIfAuthenticated";

export default function RegisterPage() {
  const { register } = useAuth();
  const router = useRouter();
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const [oauthBusy, setOauthBusy] = useState<"facebook" | "google" | "sso" | null>(null);
  const [password, setPassword] = useState("");
  const [providers, setProviders] = useState<AuthProviderFlags>({
    google: false,
    facebook: false,
    sso: false,
  });

  useEffect(() => {
    api<Partial<AuthProviderFlags>>("/api/v1/auth/providers")
      .then((r) =>
        setProviders({
          google: Boolean(r.google),
          facebook: Boolean(r.facebook),
          sso: false,
        }),
      )
      .catch(() => setProviders({ google: false, facebook: false, sso: false }));
  }, []);

  async function startOAuth(provider: "google" | "facebook") {
    setOauthBusy(provider);
    setError("");
    try {
      const { getSupabaseBrowserClient } = await import("@/lib/supabaseAuth");
      const supabase = await getSupabaseBrowserClient();
      if (supabase) {
        const { error: oauthErr } = await supabase.auth.signInWithOAuth({
          provider,
          options: { redirectTo: `${window.location.origin}/auth/callback` },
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
        err instanceof ApiError ? err.message : `${label} sign-up is currently unavailable.`,
      );
      setOauthBusy(null);
    }
  }

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const fd = new FormData(e.currentTarget);
    const fullName = String(fd.get("fullName") || "").trim();
    const email = String(fd.get("email") || "").trim();
    const organizationName = String(fd.get("organizationName") || "").trim();
    if (fullName.length < 2) {
      setError("Enter your full name (at least 2 characters).");
      return;
    }
    if (!email || !email.includes("@")) {
      setError("Enter a valid email address.");
      return;
    }
    if (password.length < 8) {
      setError("Choose a password of at least 8 characters.");
      return;
    }
    if (organizationName.length < 2) {
      setError("Enter your organization name.");
      return;
    }
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await register({
        email,
        password,
        fullName,
        organizationName,
      });
      const org = localStorage.getItem("lo_org");
      router.replace(org ? `/app/${org}/dashboard` : "/onboarding");
    } catch (err) {
      if (err instanceof ApiError && err.status === 200) {
        setNotice(err.message);
      } else {
        setError(err instanceof ApiError ? err.message : "Registration failed.");
      }
    } finally {
      setBusy(false);
    }
  }

  const hasSocial = providers.facebook || providers.google;

  return (
    <RedirectIfAuthenticated>
      <AuthLayout
        title="Create your account"
        footer={
          <>
            Already have an account?{" "}
            <Link className="font-semibold text-electric hover:text-electric-dim" href="/login">
              Sign in
            </Link>
          </>
        }
      >
        {error ? <ErrorBanner message={error} /> : null}
        {notice ? (
          <div
            role="status"
            className="mb-4 flex items-start gap-2.5 rounded-lg border border-success/25 bg-success-soft px-3.5 py-3 text-sm text-success"
          >
            <CheckCircle2 className="mt-0.5 size-4 shrink-0" aria-hidden />
            <span>{notice}</span>
          </div>
        ) : null}

        {hasSocial ? (
          <>
            <OAuthButtons
              providers={providers}
              busyProvider={oauthBusy}
              disabled={busy}
              onFacebook={() => void startOAuth("facebook")}
              onGoogle={() => void startOAuth("google")}
            />
            <div className="my-5 flex items-center gap-3 text-xs text-slate-mute">
              <span className="h-px flex-1 bg-slate-line" />
              <span>or</span>
              <span className="h-px flex-1 bg-slate-line" />
            </div>
          </>
        ) : null}

        <form onSubmit={onSubmit} className="space-y-3.5" noValidate>
          <div>
            <label className="sr-only" htmlFor="reg-name">
              Full name
            </label>
            <div className="relative">
              <User
                className="pointer-events-none absolute left-3.5 top-1/2 size-4 -translate-y-1/2 text-slate-mute"
                aria-hidden
              />
              <input
                id="reg-name"
                className="field h-11 pl-10"
                name="fullName"
                placeholder="Full name"
                required
                minLength={2}
                autoComplete="name"
              />
            </div>
          </div>

          <div>
            <label className="sr-only" htmlFor="reg-email">
              Work email
            </label>
            <div className="relative">
              <Mail
                className="pointer-events-none absolute left-3.5 top-1/2 size-4 -translate-y-1/2 text-slate-mute"
                aria-hidden
              />
              <input
                id="reg-email"
                className="field h-11 pl-10"
                name="email"
                type="email"
                placeholder="Enter your email"
                required
                autoComplete="email"
              />
            </div>
          </div>

          <div>
            <label className="sr-only" htmlFor="reg-password">
              Password
            </label>
            <PasswordInput
              id="reg-password"
              name="password"
              leadingIcon
              placeholder="Password (min. 8 characters)"
              required
              minLength={8}
              autoComplete="new-password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
            />
            <PasswordStrengthMeter password={password} />
          </div>

          <div>
            <label className="sr-only" htmlFor="reg-org">
              Organization name
            </label>
            <div className="relative">
              <Building2
                className="pointer-events-none absolute left-3.5 top-1/2 size-4 -translate-y-1/2 text-slate-mute"
                aria-hidden
              />
              <input
                id="reg-org"
                className="field h-11 pl-10"
                name="organizationName"
                placeholder="Organization name"
                required
                minLength={2}
                autoComplete="organization"
              />
            </div>
          </div>

          <button
            type="submit"
            className="btn-signal mt-1 h-11 w-full text-sm font-semibold"
            disabled={busy || Boolean(oauthBusy)}
          >
            {busy ? "Creating account…" : "Create account"}
          </button>
        </form>
      </AuthLayout>
    </RedirectIfAuthenticated>
  );
}
