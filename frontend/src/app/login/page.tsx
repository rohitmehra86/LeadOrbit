"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { FormEvent, Suspense, useState } from "react";
import { useAuth } from "@/lib/auth";
import { ApiError } from "@/lib/api";
import { redirectToMetaConnectIfNeeded } from "@/lib/metaAutoConnect";
import { ErrorBanner, LoadingBlock } from "@/components/ui";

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
  const next = search.get("next");

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    const fd = new FormData(e.currentTarget);
    try {
      await login(String(fd.get("email")), String(fd.get("password")));
      const nextOrg = localStorage.getItem("lo_org") || orgId;
      // Explicit deep-link wins; otherwise auto-fetch Meta assets after login.
      if (next && next.startsWith("/") && !next.includes("/dashboard")) {
        router.push(next);
        return;
      }
      const token = localStorage.getItem("lo_token");
      if (token && nextOrg) {
        const redirected = await redirectToMetaConnectIfNeeded(token, nextOrg);
        if (redirected) return;
      }
      router.push(nextOrg ? `/app/${nextOrg}/dashboard` : "/onboarding");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Login failed");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="flex min-h-screen items-center justify-center bg-orbit px-4">
      <form onSubmit={onSubmit} className="panel w-full max-w-md animate-rise p-8">
        <p className="font-display text-3xl font-bold">
          Lead<span className="text-signal">Orbit</span>
        </p>
        <h1 className="mt-2 text-lg font-semibold">Sign in to your organization</h1>
        {next?.includes("/meta") ? (
          <p className="mt-2 text-sm text-ink-mute">
            Finish signing in to complete your Meta connection.
          </p>
        ) : null}
        {error ? (
          <div className="mt-4">
            <ErrorBanner message={error} />
          </div>
        ) : null}
        <label className="label mt-6">Email</label>
        <input className="field" name="email" type="email" required autoComplete="email" />
        <label className="label mt-4">Password</label>
        <input
          className="field"
          name="password"
          type="password"
          required
          autoComplete="current-password"
        />
        <button className="btn-primary mt-6 w-full" disabled={busy}>
          {busy ? "Signing in…" : "Sign in"}
        </button>
        <p className="mt-4 text-center text-sm text-ink-mute">
          <Link className="font-semibold text-signal-dim" href="/forgot-password">
            Forgot password
          </Link>
          {" · "}
          New here?{" "}
          <Link className="font-semibold text-signal-dim" href="/register">
            Create account
          </Link>
        </p>
      </form>
    </div>
  );
}
