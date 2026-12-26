"use client";

import { Suspense, useEffect, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { getSupabaseBrowserClient } from "@/lib/supabaseAuth";
import { AuthLayout } from "@/components/auth/AuthLayout";
import { ErrorBanner } from "@/components/ui";
import { SessionCheckScreen } from "@/components/auth/SessionCheckScreen";
import { resolveWorkspacePath, safeRedirect } from "@/lib/safeRedirect";
import type { AuthResponse } from "@/lib/types";

export default function AuthCallbackPage() {
  return (
    <Suspense fallback={<SessionCheckScreen label="Completing sign-in…" />}>
      <CallbackInner />
    </Suspense>
  );
}

function CallbackInner() {
  const search = useSearchParams();
  const router = useRouter();
  const { setSession } = useAuth();
  const [error, setError] = useState("");
  const rawNext = search.get("next") || search.get("redirect") || search.get("returnTo");
  const safeNext = rawNext ? safeRedirect(rawNext, "") : "";

  useEffect(() => {
    let cancelled = false;
    async function finish() {
      const supabase = await getSupabaseBrowserClient();
      if (supabase) {
        const code = search.get("code");
        if (code) {
          const exchanged = await supabase.auth.exchangeCodeForSession(code);
          if (exchanged.error) {
            if (!cancelled) setError("Sign-in failed.");
            return;
          }
        }
        const session = await supabase.auth.getSession();
        const access = session.data.session?.access_token;
        if (!access) {
          if (!cancelled) setError("Missing authorization code.");
          return;
        }
        const linked = await api<AuthResponse>("/api/v1/auth/session", {
          method: "POST",
          token: access,
          body: {},
        });
        if (linked.mfaRequired) {
          const nextQuery = safeNext ? `&next=${encodeURIComponent(safeNext)}` : "";
          router.replace(`/mfa?challengeId=supabase${nextQuery}`);
          return;
        }
        setSession(linked.token, linked.user, linked.organizations);
        const org = linked.organizations[0]?.orgId;
        if (linked.mfaEnrollmentRequired && org) {
          router.replace(`/app/${org}/settings/security`);
          return;
        }
        router.replace(safeNext || resolveWorkspacePath(linked.organizations, localStorage.getItem("lo_org")));
        return;
      }

      const code = search.get("code");
      if (!code) {
        setError("Missing authorization code.");
        return;
      }
      const data = await api<AuthResponse>("/api/v1/auth/google/callback", {
        method: "POST",
        body: { code },
      });
      if (data.mfaRequired && data.challengeId) {
        const nextQuery = safeNext ? `&next=${encodeURIComponent(safeNext)}` : "";
        router.replace(`/mfa?challengeId=${encodeURIComponent(data.challengeId)}${nextQuery}`);
        return;
      }
      setSession(data.token, data.user, data.organizations);
      router.replace(safeNext || resolveWorkspacePath(data.organizations, localStorage.getItem("lo_org")));
    }
    finish().catch((e) => setError(e instanceof ApiError ? e.message : "Sign-in failed."));
    return () => {
      cancelled = true;
    };
  }, [router, safeNext, search, setSession]);

  return (
    <AuthLayout title="Completing sign-in" subtitle="Finishing your secure workspace redirect.">
      {error ? (
        <ErrorBanner message={error} />
      ) : (
        <div className="flex items-center gap-2.5 text-sm text-slate-mute" role="status">
          <span
            aria-hidden
            className="inline-block h-4 w-4 animate-spin rounded-full border-2 border-slate-line border-t-electric"
          />
          <span>Verifying session…</span>
        </div>
      )}
    </AuthLayout>
  );
}
