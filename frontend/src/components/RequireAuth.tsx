"use client";

import Link from "next/link";
import { useAuth } from "@/lib/auth";
import { useRouter } from "next/navigation";
import { useEffect, useMemo } from "react";
import { ErrorBanner, LoadingBlock } from "./ui";

export function RequireAuth({ children }: { children: React.ReactNode }) {
  const { token, loading, sessionError, refresh } = useAuth();
  const router = useRouter();

  const nextPath = useMemo(() => {
    if (typeof window === "undefined") return "/";
    return `${window.location.pathname}${window.location.search}`;
  }, []);

  useEffect(() => {
    if (!loading && !token && !sessionError) {
      router.replace(`/login?next=${encodeURIComponent(nextPath)}`);
    }
  }, [loading, token, sessionError, router, nextPath]);

  if (loading) return <LoadingBlock label="Checking session…" />;

  if (sessionError) {
    return (
      <div className="mx-auto max-w-lg bg-orbit p-8">
        <ErrorBanner message={sessionError} />
        <p className="mt-3 text-sm text-ink-mute">
          Could not restore your session. Sign in again to continue — Meta asset pick after OAuth does
          not require this gate.
        </p>
        <div className="mt-4 flex flex-wrap gap-2">
          <button className="btn-ghost" type="button" onClick={() => void refresh()}>
            Retry
          </button>
          <Link className="btn-primary" href={`/login?next=${encodeURIComponent(nextPath)}`}>
            Sign in
          </Link>
        </div>
      </div>
    );
  }

  if (!token) return null;
  return <>{children}</>;
}
