"use client";

import { Suspense, useEffect, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { getSupabaseBrowserClient } from "@/lib/supabaseAuth";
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
    let cancelled = false;
    async function finish() {
      const supabase = await getSupabaseBrowserClient();
      if (supabase) {
        const code = search.get("code");
        if (code) {
          const exchanged = await supabase.auth.exchangeCodeForSession(code);
          if (exchanged.error) {
            if (!cancelled) setError("Sign-in failed");
            return;
          }
        }
        const session = await supabase.auth.getSession();
        const access = session.data.session?.access_token;
        if (!access) {
          if (!cancelled) setError("Missing authorization code");
          return;
        }
        const linked = await api<AuthResponse>("/api/v1/auth/session", {
          method: "POST",
          token: access,
          body: {},
        });
        if (linked.mfaRequired) {
          router.replace("/mfa?challengeId=supabase");
          return;
        }
        setSession(linked.token, linked.user, linked.organizations);
        const org = linked.organizations[0]?.orgId;
        if (linked.mfaEnrollmentRequired && org) {
          router.replace(`/app/${org}/settings/security`);
          return;
        }
        router.replace(org ? `/app/${org}/dashboard` : "/onboarding");
        return;
      }

      const code = search.get("code");
      if (!code) {
        setError("Missing authorization code");
        return;
      }
      const data = await api<AuthResponse>("/api/v1/auth/google/callback", {
        method: "POST",
        body: { code },
      });
      if (data.mfaRequired && data.challengeId) {
        router.replace(`/mfa?challengeId=${encodeURIComponent(data.challengeId)}`);
        return;
      }
      setSession(data.token, data.user, data.organizations);
      const org = data.organizations[0]?.orgId;
      router.replace(org ? `/app/${org}/dashboard` : "/onboarding");
    }
    finish().catch((e) => setError(e instanceof ApiError ? e.message : "Sign-in failed"));
    return () => {
      cancelled = true;
    };
  }, [router, search, setSession]);

  return (
    <AuthLayout title="Completing sign-in" subtitle="Finishing the secure redirect.">
      {error ? <ErrorBanner message={error} /> : <p className="text-sm text-slate-mute">Please wait…</p>}
    </AuthLayout>
  );
}
