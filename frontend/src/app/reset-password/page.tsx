"use client";

import Link from "next/link";
import { FormEvent, Suspense, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { ErrorBanner, LoadingBlock } from "@/components/ui";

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

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    const fd = new FormData(e.currentTarget);
    try {
      await api("/api/v1/auth/password/reset", {
        method: "POST",
        body: { token, password: String(fd.get("password")) },
      });
      router.push("/login?error=Password%20updated%20—%20sign%20in");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Reset failed");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="flex min-h-screen items-center justify-center bg-orbit px-4">
      <form onSubmit={onSubmit} className="panel w-full max-w-md p-8">
        <h1 className="font-display text-2xl font-bold">Choose a new password</h1>
        {error ? (
          <div className="mt-4">
            <ErrorBanner message={error} />
          </div>
        ) : null}
        <label className="label mt-6">New password</label>
        <input className="field" name="password" type="password" minLength={8} required />
        <button className="btn-primary mt-6 w-full" disabled={busy || !token}>
          {busy ? "Saving…" : "Update password"}
        </button>
        <p className="mt-4 text-center text-sm">
          <Link href="/login" className="font-semibold text-signal-dim">
            Sign in
          </Link>
        </p>
      </form>
    </div>
  );
}
