"use client";

import Link from "next/link";
import { FormEvent, Suspense, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { ErrorBanner, LoadingBlock } from "@/components/ui";
import { AuthLayout } from "@/components/auth/AuthLayout";
import { PasswordInput } from "@/components/auth/PasswordInput";
import { PasswordStrengthMeter } from "@/components/auth/PasswordStrengthMeter";

export default function ResetPasswordPage() {
  return (
    <Suspense fallback={<LoadingBlock label="Loading…" />}>
      <ResetForm />
    </Suspense>
  );
}

function ResetForm() {
  const search = useSearchParams();
  const router = useRouter();
  const token = search.get("token") || "";
  const [error, setError] = useState(token ? "" : "Missing reset token");
  const [busy, setBusy] = useState(false);
  const [password, setPassword] = useState("");

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    try {
      await api("/api/v1/auth/password/reset", {
        method: "POST",
        body: { token, password },
      });
      router.push("/login?error=Password%20updated%20—%20sign%20in");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Reset failed");
    } finally {
      setBusy(false);
    }
  }

  return (
    <AuthLayout title="Choose a new password" subtitle="This signs out other sessions for the account.">
      {error ? <ErrorBanner message={error} /> : null}
      <form onSubmit={onSubmit} className="space-y-4">
        <div>
          <label className="label">New password</label>
          <PasswordInput
            name="password"
            minLength={8}
            required
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />
          <PasswordStrengthMeter password={password} />
        </div>
        <button className="btn-signal w-full" disabled={busy || !token}>
          {busy ? "Saving…" : "Update password"}
        </button>
      </form>
      <p className="mt-4 text-center text-sm">
        <Link href="/login" className="font-semibold text-electric">
          Sign in
        </Link>
      </p>
    </AuthLayout>
  );
}
