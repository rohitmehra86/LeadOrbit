"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { FormEvent, useState } from "react";
import { useAuth } from "@/lib/auth";
import { ApiError } from "@/lib/api";
import { ErrorBanner } from "@/components/ui";
import { AuthLayout } from "@/components/auth/AuthLayout";
import { PasswordInput } from "@/components/auth/PasswordInput";
import { PasswordStrengthMeter } from "@/components/auth/PasswordStrengthMeter";

export default function RegisterPage() {
  const { register } = useAuth();
  const router = useRouter();
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const [password, setPassword] = useState("");

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    setNotice("");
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
      if (err instanceof ApiError && err.status === 200) {
        setNotice(err.message);
      } else {
        setError(err instanceof ApiError ? err.message : "Registration failed");
      }
    } finally {
      setBusy(false);
    }
  }

  return (
    <AuthLayout
      title="Create your account"
      subtitle="Set up a LeadOrbit organization for your brokerage team."
      headerAction={
        <>
          Already registered?{" "}
          <Link className="font-semibold text-electric" href="/login">
            Sign in
          </Link>
        </>
      }
    >
      {error ? <ErrorBanner message={error} /> : null}
      {notice ? <p className="mb-4 text-sm text-success">{notice}</p> : null}
      <form onSubmit={onSubmit} className="space-y-4">
        <div>
          <label className="label">Full name</label>
          <input className="field" name="fullName" required minLength={2} />
        </div>
        <div>
          <label className="label">Work email</label>
          <input className="field" name="email" type="email" required autoComplete="email" />
        </div>
        <div>
          <label className="label">Password</label>
          <PasswordInput
            name="password"
            required
            minLength={8}
            autoComplete="new-password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />
          <PasswordStrengthMeter password={password} />
        </div>
        <div>
          <label className="label">Organization name</label>
          <input className="field" name="organizationName" required minLength={2} />
        </div>
        <button className="btn-signal w-full" disabled={busy}>
          {busy ? "Creating…" : "Create organization"}
        </button>
      </form>
    </AuthLayout>
  );
}
