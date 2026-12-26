"use client";

import Link from "next/link";
import { FormEvent, useState } from "react";
import { CheckCircle2 } from "lucide-react";
import { api, ApiError } from "@/lib/api";
import { ErrorBanner } from "@/components/ui";
import { AuthLayout } from "@/components/auth/AuthLayout";
import { RedirectIfAuthenticated } from "@/components/auth/RedirectIfAuthenticated";
import { safeRedirect } from "@/lib/safeRedirect";

export default function ForgotPasswordPage() {
  const [error, setError] = useState("");
  const [result, setResult] = useState<{ message?: string; resetUrl?: string; note?: string } | null>(
    null,
  );
  const [busy, setBusy] = useState(false);

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const fd = new FormData(e.currentTarget);
    const email = String(fd.get("email") || "").trim();
    if (!email || !email.includes("@")) {
      setError("Enter a valid work email address.");
      return;
    }
    setBusy(true);
    setError("");
    setResult(null);
    try {
      const { getSupabaseBrowserClient } = await import("@/lib/supabaseAuth");
      const supabase = await getSupabaseBrowserClient();
      if (supabase) {
        await supabase.auth.resetPasswordForEmail(email, {
          redirectTo: `${window.location.origin}/reset-password`,
        });
        setResult({
          message: "If an account exists for that email, a password reset link has been sent.",
        });
        return;
      }
      const res = await api<{ message: string; resetUrl?: string; note?: string }>(
        "/api/v1/auth/password/forgot",
        { method: "POST", body: { email } },
      );
      setResult(res);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Request failed");
    } finally {
      setBusy(false);
    }
  }

  return (
    <RedirectIfAuthenticated>
      <AuthLayout
        title="Reset your password"
        subtitle="Enter your work email and we'll send a reset link if an account exists."
        footer={
          <Link href="/login" className="font-semibold text-electric hover:text-electric-dim">
            Back to sign in
          </Link>
        }
      >
        {error ? <ErrorBanner message={error} /> : null}
        {result ? (
          <div
            role="status"
            className="mb-4 flex items-start gap-2.5 rounded-lg border border-electric/25 bg-electric-soft px-3.5 py-3 text-sm text-ink"
          >
            <CheckCircle2 className="mt-0.5 size-4 shrink-0 text-electric" aria-hidden />
            <div>
              <p>{result.message}</p>
              {result.resetUrl ? (
                <p className="mt-2 break-all text-xs">
                  Dev reset link:{" "}
                  <Link
                    className="font-semibold text-electric"
                    href={safeRedirect(result.resetUrl.replace(/^https?:\/\/[^/]+/, ""), "/reset-password")}
                  >
                    Open reset form
                  </Link>
                </p>
              ) : null}
            </div>
          </div>
        ) : null}
        <form onSubmit={onSubmit} className="space-y-4" noValidate>
          <div>
            <label className="label" htmlFor="forgot-email">
              Work email
            </label>
            <input
              id="forgot-email"
              className="field"
              name="email"
              type="email"
              placeholder="name@company.com"
              required
              autoComplete="email"
            />
          </div>
          <button className="btn-signal h-11 w-full" disabled={busy}>
            {busy ? "Sending link…" : "Send reset link"}
          </button>
        </form>
      </AuthLayout>
    </RedirectIfAuthenticated>
  );
}
