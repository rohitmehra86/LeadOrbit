"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { FormEvent, useState } from "react";
import { useAuth } from "@/lib/auth";
import { ApiError } from "@/lib/api";
import { ErrorBanner } from "@/components/ui";

export default function LoginPage() {
  const { login, orgId } = useAuth();
  const router = useRouter();
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    const fd = new FormData(e.currentTarget);
    try {
      await login(String(fd.get("email")), String(fd.get("password")));
      const nextOrg = localStorage.getItem("lo_org") || orgId;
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
        {error ? <div className="mt-4"><ErrorBanner message={error} /></div> : null}
        <label className="label mt-6">Email</label>
        <input className="field" name="email" type="email" required autoComplete="email" />
        <label className="label mt-4">Password</label>
        <input className="field" name="password" type="password" required autoComplete="current-password" />
        <button className="btn-primary mt-6 w-full" disabled={busy}>
          {busy ? "Signing in…" : "Sign in"}
        </button>
        <p className="mt-4 text-center text-sm text-ink-mute">
          New here? <Link className="font-semibold text-signal-dim" href="/register">Create account</Link>
        </p>
      </form>
    </div>
  );
}
