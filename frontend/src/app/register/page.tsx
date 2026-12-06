"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { FormEvent, useState } from "react";
import { useAuth } from "@/lib/auth";
import { ApiError } from "@/lib/api";
import { ErrorBanner } from "@/components/ui";

export default function RegisterPage() {
  const { register } = useAuth();
  const router = useRouter();
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    const fd = new FormData(e.currentTarget);
    try {
      await register({
        email: String(fd.get("email")),
        password: String(fd.get("password")),
        fullName: String(fd.get("fullName")),
        organizationName: String(fd.get("organizationName")),
      });
      const org = localStorage.getItem("lo_org");
      router.push(org ? `/app/${org}/dashboard` : "/onboarding");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Registration failed");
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
            Stand up your brokerage workspace in minutes.
          </h2>
          <p className="mt-3 max-w-sm text-sm text-white/60">
            Meta connection is optional. Start with Campaign Wizard and CRM, connect ads when ready.
          </p>
        </div>
        <p className="text-xs text-white/40">© LeadOrbit</p>
      </div>
      <div className="flex flex-1 items-center justify-center px-4 py-10">
        <form onSubmit={onSubmit} className="panel w-full max-w-lg animate-rise p-8">
          <p className="text-lg font-semibold lg:hidden">
            Lead<span className="text-electric">Orbit</span>
          </p>
          <h1 className="mt-2 text-xl font-semibold tracking-tight">Create organization</h1>
          <p className="mt-1 text-sm text-slate-mute">Your multi-tenant workspace for ads → leads → revenue.</p>
          {error ? (
            <div className="mt-4">
              <ErrorBanner message={error} />
            </div>
          ) : null}
          <div className="mt-6 grid gap-4 sm:grid-cols-2">
            <div className="sm:col-span-2">
              <label className="label">Full name</label>
              <input className="field" name="fullName" required minLength={2} />
            </div>
            <div className="sm:col-span-2">
              <label className="label">Work email</label>
              <input className="field" name="email" type="email" required />
            </div>
            <div className="sm:col-span-2">
              <label className="label">Password (min 8)</label>
              <input className="field" name="password" type="password" required minLength={8} />
            </div>
            <div className="sm:col-span-2">
              <label className="label">Organization name</label>
              <input
                className="field"
                name="organizationName"
                required
                minLength={2}
                placeholder="VRS Homes"
              />
            </div>
          </div>
          <button className="btn-signal mt-6 w-full" disabled={busy}>
            {busy ? "Creating…" : "Create organization"}
          </button>
          <p className="mt-4 text-center text-sm text-slate-mute">
            Already registered?{" "}
            <Link className="font-semibold text-electric" href="/login">
              Sign in
            </Link>
          </p>
        </form>
      </div>
    </div>
  );
}
