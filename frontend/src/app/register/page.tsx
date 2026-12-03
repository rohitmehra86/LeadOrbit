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
      // Meta is optional — land on dashboard; connect later from Meta Connect.
      router.push(org ? `/app/${org}/dashboard` : "/onboarding");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Registration failed");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="flex min-h-screen items-center justify-center bg-orbit px-4 py-10">
      <form onSubmit={onSubmit} className="panel w-full max-w-lg animate-rise p-8">
        <p className="font-display text-3xl font-bold">
          Lead<span className="text-signal">Orbit</span>
        </p>
        <h1 className="mt-2 text-lg font-semibold">Create your brokerage workspace</h1>
        <p className="mt-2 text-sm text-ink-mute">
          Meta Ads connection is optional — you can connect your own Meta Business later.
        </p>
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
        <p className="mt-3 text-center text-xs text-ink-mute">
          By creating an account you agree to our{" "}
          <Link className="font-semibold text-signal-dim" href="/terms">
            Terms
          </Link>{" "}
          and{" "}
          <Link className="font-semibold text-signal-dim" href="/privacy">
            Privacy Policy
          </Link>
          .
        </p>
        <p className="mt-4 text-center text-sm text-ink-mute">
          Already registered?{" "}
          <Link className="font-semibold text-signal-dim" href="/login">
            Sign in
          </Link>
        </p>
      </form>
    </div>
  );
}
