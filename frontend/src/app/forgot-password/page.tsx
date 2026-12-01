"use client";

import Link from "next/link";
import { FormEvent, useState } from "react";
import { api, ApiError } from "@/lib/api";
import { ErrorBanner } from "@/components/ui";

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
    <div className="flex min-h-screen items-center justify-center bg-orbit px-4">
      <form onSubmit={onSubmit} className="panel w-full max-w-md p-8">
        <h1 className="font-display text-2xl font-bold">Reset password</h1>
        <p className="mt-2 text-sm text-ink-mute">
          We issue a secure reset token. Email delivery is provider-dependent.
        </p>
        {error ? (
          <div className="mt-4">
            <ErrorBanner message={error} />
          </div>
        ) : null}
        {result ? (
          <div className="mt-4 rounded-xl border border-signal/30 bg-signal/10 p-3 text-sm">
            <p>{result.message}</p>
            {result.resetUrl ? (
              <p className="mt-2 break-all">
                Dev reset link:{" "}
                <Link className="font-semibold text-signal-dim" href={result.resetUrl.replace(/^https?:\/\/[^/]+/, "")}>
                  Open reset form
                </Link>
              </p>
            ) : null}
            {result.note ? <p className="mt-2 text-ink-mute">{result.note}</p> : null}
          </div>
        ) : null}
        <label className="label mt-6">Email</label>
        <input className="field" name="email" type="email" required />
        <button className="btn-primary mt-6 w-full" disabled={busy}>
          {busy ? "Sending…" : "Send reset link"}
        </button>
        <p className="mt-4 text-center text-sm">
          <Link href="/login" className="font-semibold text-signal-dim">
            Back to sign in
          </Link>
        </p>
      </form>
    </div>
  );
}
