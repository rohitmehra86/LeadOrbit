"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { FormEvent, useState } from "react";
import { ArrowRight, CheckCircle2 } from "lucide-react";
import { useAuth } from "@/lib/auth";
import { ApiError } from "@/lib/api";
import { ErrorBanner } from "@/components/ui";
import { AuthLayout } from "@/components/auth/AuthLayout";
import { PasswordInput } from "@/components/auth/PasswordInput";
import { PasswordStrengthMeter } from "@/components/auth/PasswordStrengthMeter";
import { RedirectIfAuthenticated } from "@/components/auth/RedirectIfAuthenticated";

export default function RegisterPage() {
  const { register } = useAuth();
  const router = useRouter();
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const [password, setPassword] = useState("");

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
      setError("Enter a valid work email address.");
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
        setError(err instanceof ApiError ? err.message : "Registration failed");
      }
    } finally {
      setBusy(false);
    }
  }

  return (
    <RedirectIfAuthenticated>
      <AuthLayout
        title="Create your workspace"
        subtitle="Set up an isolated LeadOrbit organization for your real-estate team."
        headerAction={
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
        <form onSubmit={onSubmit} className="space-y-4" noValidate>
          <div>
            <label className="label" htmlFor="reg-name">
              Full name
            </label>
            <input
              id="reg-name"
              className="field"
              name="fullName"
              placeholder="Aarav Mehta"
              required
              minLength={2}
              autoComplete="name"
            />
          </div>
          <div>
            <label className="label" htmlFor="reg-email">
              Work email
            </label>
            <input
              id="reg-email"
              className="field"
              name="email"
              type="email"
              placeholder="name@company.com"
              required
              autoComplete="email"
            />
          </div>
          <div>
            <label className="label" htmlFor="reg-password">
              Password
            </label>
            <PasswordInput
              id="reg-password"
              name="password"
              placeholder="Minimum 8 characters"
              required
              minLength={8}
              autoComplete="new-password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
            />
            <PasswordStrengthMeter password={password} />
          </div>
          <div>
            <label className="label" htmlFor="reg-org">
              Organization name
            </label>
            <input
              id="reg-org"
              className="field"
              name="organizationName"
              placeholder="Skyline Properties Pvt. Ltd."
              required
              minLength={2}
              autoComplete="organization"
            />
          </div>
          <button className="btn-signal h-11 w-full" disabled={busy}>
            {busy ? (
              "Creating workspace…"
            ) : (
              <>
                Create organization
                <ArrowRight className="size-4" aria-hidden />
              </>
            )}
          </button>
        </form>
      </AuthLayout>
    </RedirectIfAuthenticated>
  );
}
