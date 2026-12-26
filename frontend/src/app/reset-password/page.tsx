"use client";

import Link from "next/link";
import { FormEvent, Suspense, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { ErrorBanner } from "@/components/ui";
import { AuthLayout } from "@/components/auth/AuthLayout";
import { PasswordInput } from "@/components/auth/PasswordInput";
import { PasswordStrengthMeter } from "@/components/auth/PasswordStrengthMeter";
import { SessionCheckScreen } from "@/components/auth/SessionCheckScreen";

export default function ResetPasswordPage() {
  return (
    <Suspense fallback={<SessionCheckScreen label="Loading password reset…" />}>
      <ResetForm />
    </Suspense>
  );
}

function ResetForm() {
  const search = useSearchParams();
  const router = useRouter();
  const token = search.get("token") || search.get("code") || "";
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [password, setPassword] = useState("");

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (password.length < 8) {
      setError("Choose a password of at least 8 characters.");
      return;
    }
    setBusy(true);
    setError("");
    try {
      const { getSupabaseBrowserClient } = await import("@/lib/supabaseAuth");
      const supabase = await getSupabaseBrowserClient();
      if (supabase) {
        const code = search.get("code");
        if (code) {
          const exchanged = await supabase.auth.exchangeCodeForSession(code);
          if (exchanged.error) throw new ApiError(400, "Bad Request", "Invalid or expired reset link.");
        }
        const updated = await supabase.auth.updateUser({ password });
        if (updated.error) throw new ApiError(400, "Bad Request", "Could not update password.");
        const session = await supabase.auth.getSession();
        const access = session.data.session?.access_token;
        if (access) {
          await api("/api/v1/auth/password/revoke-after-reset", {
            method: "POST",
            token: access,
          }).catch(() => undefined);
        }
        await supabase.auth.signOut({ scope: "local" });
        router.replace("/login?notice=Password%20updated.%20Sign%20in%20with%20your%20new%20password.");
        return;
      }
      if (!token) throw new ApiError(400, "Bad Request", "Missing reset token.");
      await api("/api/v1/auth/password/reset", {
        method: "POST",
        body: { token, password },
      });
      router.replace("/login?notice=Password%20updated.%20Sign%20in%20with%20your%20new%20password.");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Password reset failed.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <AuthLayout
      title="Choose a new password"
      subtitle="Updating your password signs out all other active sessions."
      footer={
        <Link href="/login" className="font-semibold text-electric hover:text-electric-dim">
          Back to sign in
        </Link>
      }
    >
      {error ? <ErrorBanner message={error} /> : null}
      <form onSubmit={onSubmit} className="space-y-4" noValidate>
        <div>
          <label className="sr-only" htmlFor="reset-password">
            New password
          </label>
          <PasswordInput
            id="reset-password"
            name="password"
            leadingIcon
            placeholder="New password (min. 8 characters)"
            minLength={8}
            required
            autoComplete="new-password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />
          <PasswordStrengthMeter password={password} />
        </div>
        <button className="btn-signal h-11 w-full text-sm font-semibold" disabled={busy}>
          {busy ? "Updating password…" : "Update password"}
        </button>
      </form>
    </AuthLayout>
  );
}
