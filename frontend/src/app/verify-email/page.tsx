"use client";

import Link from "next/link";
import { Suspense, useEffect, useState } from "react";
import { useSearchParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { ErrorBanner, LoadingBlock } from "@/components/ui";
import { AuthLayout } from "@/components/auth/AuthLayout";

export default function VerifyEmailPage() {
  return (
    <Suspense fallback={<LoadingBlock label="Verifying…" />}>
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
            setError("Verification failed");
            return;
          }
        }
        setOk(true);
        return;
      }
      if (!token) {
        setError("Missing verification token");
        return;
      }
      api("/api/v1/auth/email/verify", { method: "POST", body: { token } })
        .then(() => setOk(true))
        .catch((e) => setError(e instanceof ApiError ? e.message : "Verification failed"));
    }
    void verify();
  }, [search, token]);

  return (
    <AuthLayout title="Email verification" subtitle="Confirming the address on this account.">
      {error ? <ErrorBanner message={error} /> : null}
      {ok ? (
        <p className="text-sm text-success">Email verified. You can continue to the app.</p>
      ) : !error ? (
        <p className="text-sm text-slate-mute">Confirming your email…</p>
      ) : null}
      <Link className="btn-signal mt-6 inline-flex" href="/login">
        Sign in
      </Link>
    </AuthLayout>
  );
}
