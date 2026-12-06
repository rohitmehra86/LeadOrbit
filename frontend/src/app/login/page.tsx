"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { FormEvent, Suspense, useState } from "react";
import { useAuth } from "@/lib/auth";
import { ApiError } from "@/lib/api";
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
      if (next && next.startsWith("/")) {
        router.push(next);
        return;
      }
      const nextOrg = localStorage.getItem("lo_org") || orgId;
      router.push(nextOrg ? `/app/${nextOrg}/dashboard` : "/onboarding");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Login failed");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="flex min-h-screen bg-orbit">
      <div className="hidden w-[42%] flex-col justify-between bg-graphite p-10 text-white lg:flex">
        <p className="text-lg font-semibold">
          Lead<span className="text-electric">Orbit</span>
        </p>
        <div>
          <h2 className="text-3xl font-semibold leading-tight tracking-tight">
            Enterprise blue for real estate growth teams.
          </h2>
          <p className="mt-3 max-w-sm text-sm text-white/60">
            Campaign Wizard, AI Studio, Meta launches and CRM — one graphite workspace.
          </p>
        </div>
        <p className="text-xs text-white/40">© LeadOrbit</p>
      </div>
      <div className="flex flex-1 items-center justify-center px-4 py-10">
        <form onSubmit={onSubmit} className="panel w-full max-w-md animate-rise p-8">
          <p className="text-lg font-semibold lg:hidden">
            Lead<span className="text-electric">Orbit</span>
          </p>
          <h1 className="mt-2 text-xl font-semibold tracking-tight">Sign in</h1>
          <p className="mt-1 text-sm text-slate-mute">Access your organization workspace.</p>
          {next?.includes("/meta") ? (
            <p className="mt-2 text-sm text-slate-mute">Finish signing in to complete Meta connection.</p>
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
          <button className="btn-signal mt-6 w-full" disabled={busy}>
            {busy ? "Signing in…" : "Sign in"}
          </button>
          <p className="mt-4 text-center text-sm text-slate-mute">
            <Link className="font-semibold text-electric" href="/forgot-password">
              Forgot password
            </Link>
            {" · "}
            <Link className="font-semibold text-electric" href="/register">
              Create account
            </Link>
          </p>
        </form>
      </div>
    </div>
  );
}
