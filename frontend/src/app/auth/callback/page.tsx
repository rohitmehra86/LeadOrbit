"use client";

import { Suspense, useEffect, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { AuthLayout } from "@/components/auth/AuthLayout";
import { ErrorBanner, LoadingBlock } from "@/components/ui";
import type { AuthResponse } from "@/lib/types";

export default function AuthCallbackPage() {
  return (
    <Suspense fallback={<LoadingBlock label="Completing sign-in…" />}>
      <CallbackInner />
    </Suspense>
  );
}

function CallbackInner() {
  const search = useSearchParams();
  const router = useRouter();
  const { setSession } = useAuth();
  const [error, setError] = useState("");

  useEffect(() => {
    const code = search.get("code");
    if (!code) {
      setError("Missing authorization code");
      return;
    }
    api<AuthResponse>("/api/v1/auth/google/callback", { method: "POST", body: { code } })
      .then((data) => {
        if (data.mfaRequired && data.challengeId) {
          router.replace(`/mfa?challengeId=${encodeURIComponent(data.challengeId)}`);
          return;
        }
        setSession(data.token, data.user, data.organizations);
        const org = data.organizations[0]?.orgId;
        router.replace(org ? `/app/${org}/dashboard` : "/onboarding");
      })
      .catch((e) => setError(e instanceof ApiError ? e.message : "Sign-in failed"));
  }, [router, search, setSession]);

  return (
    <AuthLayout title="Completing sign-in" subtitle="Finishing the secure redirect.">
      {error ? <ErrorBanner message={error} /> : <p className="text-sm text-slate-mute">Please wait…</p>}
    </AuthLayout>
  );
}
