"use client";

import Link from "next/link";
import { useAuth } from "@/lib/auth";
import { safeRedirect } from "@/lib/safeRedirect";
import { useRouter } from "next/navigation";
import { useEffect, useMemo } from "react";
import { ErrorBanner } from "./ui";
import { SessionCheckScreen } from "./auth/SessionCheckScreen";

export function RequireAuth({ children }: { children: React.ReactNode }) {
  const { authenticated, token, loading, sessionError, refresh } = useAuth();
  const router = useRouter();
  const isSignedIn = authenticated || Boolean(token);

  const nextPath = useMemo(() => {
    if (typeof window === "undefined") return "/onboarding";
    return safeRedirect(`${window.location.pathname}${window.location.search}`, "/onboarding");
  }, []);

  useEffect(() => {
    if (!loading && !isSignedIn && !sessionError) {
      router.replace(`/login?next=${encodeURIComponent(nextPath)}`);
    }
  }, [loading, isSignedIn, sessionError, router, nextPath]);

  if (loading) return <SessionCheckScreen label="Checking session…" />;

  if (sessionError) {
    return (
      <div className="flex min-h-screen items-center justify-center bg-orbit p-6">
        <div className="panel w-full max-w-lg p-7">
          <ErrorBanner message={sessionError} />
          <p className="mt-3 text-sm text-slate-mute">
            Could not restore your session. Retry or sign in again to continue.
          </p>
          <div className="mt-5 flex flex-wrap gap-2.5">
            <button className="btn-ghost" type="button" onClick={() => void refresh()}>
              Retry
            </button>
            <Link className="btn-signal" href={`/login?next=${encodeURIComponent(nextPath)}`}>
              Sign in
            </Link>
          </div>
        </div>
      </div>
    );
  }

  if (!isSignedIn) return <SessionCheckScreen label="Redirecting to sign-in…" />;
  return <>{children}</>;
}
