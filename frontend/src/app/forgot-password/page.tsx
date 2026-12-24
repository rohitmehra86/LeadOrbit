"use client";

import Link from "next/link";
import { FormEvent, useState } from "react";
import { api, ApiError } from "@/lib/api";
import { ErrorBanner } from "@/components/ui";
import { AuthLayout } from "@/components/auth/AuthLayout";

export default function ForgotPasswordPage() {
  const [error, setError] = useState("");
  const [result, setResult] = useState<{ message?: string; resetUrl?: string; note?: string } | null>(
    null,
  );
  const [busy, setBusy] = useState(false);

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    setResult(null);
    const fd = new FormData(e.currentTarget);
    try {
      const { getSupabaseBrowserClient } = await import("@/lib/supabaseAuth");
      const supabase = await getSupabaseBrowserClient();
      if (supabase) {
        await supabase.auth.resetPasswordForEmail(String(fd.get("email")), {
          redirectTo: `${window.location.origin}/reset-password`,
        });
        setResult({ message: "If an account exists, a reset email was attempted" });
        return;
      }
      const res = await api<{ message: string; resetUrl?: string; note?: string }>(
        "/api/v1/auth/password/forgot",
        { method: "POST", body: { email: String(fd.get("email")) } },
      );
      setResult(res);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Request failed");
    } finally {
      setBusy(false);
    }
  }

  return (
    <AuthLayout
      title="Reset password"
      subtitle="If an account exists, we send a reset link. The response does not confirm whether the email is registered."
      footer={
        <Link href="/login" className="font-semibold text-electric">
          Back to sign in
        </Link>
      }
    >
      {error ? <ErrorBanner message={error} /> : null}
      {result ? (
        <div className="mb-4 rounded-xl border border-electric/20 bg-electric-soft p-3 text-sm">
          <p>{result.message}</p>
          {result.resetUrl ? (
            <p className="mt-2 break-all">
              Dev reset link:{" "}
              <Link className="font-semibold text-electric" href={result.resetUrl.replace(/^https?:\/\/[^/]+/, "")}>
                Open reset form
              </Link>
            </p>
          ) : null}
        </div>
      ) : null}
      <form onSubmit={onSubmit} className="space-y-4">
        <div>
          <label className="label">Email</label>
          <input className="field" name="email" type="email" required />
        </div>
        <button className="btn-signal w-full" disabled={busy}>
          {busy ? "Sending…" : "Send reset link"}
        </button>
      </form>
    </AuthLayout>
  );
}
