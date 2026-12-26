"use client";

import Link from "next/link";
import { Suspense, useEffect, useState } from "react";
import { useSearchParams } from "next/navigation";
import { CheckCircle2 } from "lucide-react";
import { api, ApiError } from "@/lib/api";
import { ErrorBanner } from "@/components/ui";
import { AuthLayout } from "@/components/auth/AuthLayout";
import { SessionCheckScreen } from "@/components/auth/SessionCheckScreen";

export default function VerifyEmailPage() {
  return (
    <Suspense fallback={<SessionCheckScreen label="Verifying email…" />}>
      <VerifyInner />
    </Suspense>
  );
}

function VerifyInner() {
  const search = useSearchParams();
  const token = search.get("token") || "";
  const [error, setError] = useState("");
  const [ok, setOk] = useState(false);

  useEffect(() => {
    async function verify() {
      const { getSupabaseBrowserClient } = await import("@/lib/supabaseAuth");
      const supabase = await getSupabaseBrowserClient();
      const code = search.get("code") || search.get("token_hash");
      if (supabase && (code || search.get("type"))) {
        if (search.get("code")) {
          const exchanged = await supabase.auth.exchangeCodeForSession(search.get("code") || "");
          if (exchanged.error) {
            setError("Email verification link is invalid or expired.");
            return;
          }
        }
        setOk(true);
        return;
      }
      if (!token) {
        setError("Missing verification token.");
        return;
      }
      api("/api/v1/auth/email/verify", { method: "POST", body: { token } })
        .then(() => setOk(true))
        .catch((e) => setError(e instanceof ApiError ? e.message : "Verification failed."));
    }
    void verify();
  }, [search, token]);

  return (
    <AuthLayout
      title="Email verification"
      subtitle="Confirming the work email address associated with this account."
    >
      {error ? <ErrorBanner message={error} /> : null}
      {ok ? (
        <div
          role="status"
          className="flex items-start gap-2.5 rounded-lg border border-success/25 bg-success-soft px-3.5 py-3 text-sm text-success"
        >
          <CheckCircle2 className="mt-0.5 size-4 shrink-0" aria-hidden />
          <span>Your email address is verified. You can now sign in to your workspace.</span>
        </div>
      ) : !error ? (
        <div className="flex items-center gap-2.5 text-sm text-slate-mute" role="status">
          <span
            aria-hidden
            className="inline-block h-4 w-4 animate-spin rounded-full border-2 border-slate-line border-t-electric"
          />
          <span>Confirming your email…</span>
        </div>
      ) : null}
      <Link className="btn-signal mt-6 h-11 w-full" href="/login">
        Continue to sign in
      </Link>
    </AuthLayout>
  );
}
