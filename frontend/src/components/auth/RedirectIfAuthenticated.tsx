"use client";

import { useEffect, type ReactNode } from "react";
import { useRouter } from "next/navigation";
import { useAuth } from "@/lib/auth";
import { safeRedirect } from "@/lib/safeRedirect";
import { SessionCheckScreen } from "./SessionCheckScreen";

export function resolveAuthenticatedDestination(params: {
  next?: string | null;
  workspacePath: string;
  mfaEnrollmentRequired: boolean;
  orgId: string | null;
}): string {
  if (params.mfaEnrollmentRequired && params.orgId) {
    return `/app/${params.orgId}/settings/security`;
  }
  return params.next
    ? safeRedirect(params.next, params.workspacePath)
    : params.workspacePath;
}

/**
 * Prevents signed-in users from seeing a flash of the public landing page or auth forms.
 * Redirects smoothly to a validated same-origin `next` path or the user's active workspace.
 */
export function RedirectIfAuthenticated({
  next,
  children,
}: {
  next?: string | null;
  children: ReactNode;
}) {
  const { authenticated, loading, workspacePath, mfaEnrollmentRequired, orgId } = useAuth();
  const router = useRouter();

  const target = resolveAuthenticatedDestination({
    next,
    workspacePath,
    mfaEnrollmentRequired,
    orgId,
  });

  useEffect(() => {
    if (!loading && authenticated) {
      router.replace(target);
    }
  }, [loading, authenticated, target, router]);

  if (loading) {
    return <SessionCheckScreen label="Checking session…" />;
  }

  if (authenticated) {
    return <SessionCheckScreen label="Opening your workspace…" />;
  }

  return <>{children}</>;
}
