"use client";

import Link from "next/link";
import { Suspense, useEffect, useState } from "react";
import { useSearchParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { ErrorBanner, LoadingBlock } from "@/components/ui";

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
    if (!token) {
      setError("Missing verification token");
      return;
    }
    api("/api/v1/auth/email/verify", { method: "POST", body: { token } })
      .then(() => setOk(true))
      .catch((e) => setError(e instanceof ApiError ? e.message : "Verification failed"));
  }, [token]);

  return (
    <div className="flex min-h-screen items-center justify-center bg-orbit px-4">
      <div className="panel w-full max-w-md p-8">
        <h1 className="font-display text-2xl font-bold">Email verification</h1>
        {error ? (
          <div className="mt-4">
            <ErrorBanner message={error} />
          </div>
        ) : null}
        {ok ? (
          <p className="mt-4 text-sm text-signal-dim">Email verified. You can continue to the app.</p>
        ) : !error ? (
          <p className="mt-4 text-sm text-ink-mute">Confirming your email…</p>
        ) : null}
        <Link className="btn-primary mt-6 inline-flex" href="/login">
          Sign in
        </Link>
      </div>
    </div>
  );
}
