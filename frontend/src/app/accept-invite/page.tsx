"use client";

import Link from "next/link";
import { FormEvent, Suspense, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { ErrorBanner, LoadingBlock } from "@/components/ui";

export default function AcceptInvitePage() {
  return (
    <Suspense fallback={<LoadingBlock label="Loading invite…" />}>
      <AcceptForm />
    </Suspense>
  );
}

function AcceptForm() {
  const search = useSearchParams();
  const router = useRouter();
  const { token: appToken, user, setSession, setOrgId } = useAuth();
  const inviteToken = search.get("token") || "";
  const [error, setError] = useState(inviteToken ? "" : "Missing invite token");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    setNotice("");
    const fd = new FormData(e.currentTarget);
    const email = String(fd.get("email") || "").trim().toLowerCase();
    const password = String(fd.get("password") || "");
    const fullName = String(fd.get("fullName") || "").trim();
    try {
      const { getSupabaseBrowserClient } = await import("@/lib/supabaseAuth");
      const supabase = await getSupabaseBrowserClient();

      if (supabase) {
        let accessToken = (await supabase.auth.getSession()).data.session?.access_token;
        if (!accessToken) {
          if (!email || password.length < 8 || fullName.length < 2) {
            throw new ApiError(400, "Bad Request", "Enter your invited email, full name, and a password of at least 8 characters.");
          }
          const signUp = await supabase.auth.signUp({
            email,
            password,
            options: {
              data: { full_name: fullName },
              emailRedirectTo: `${window.location.origin}/accept-invite?token=${encodeURIComponent(inviteToken)}`,
            },
          });
          if (signUp.error || signUp.data.user?.identities?.length === 0) {
            throw new ApiError(409, "Account exists or signup failed", "This email may already have a LeadOrbit account. Sign in with that account to accept the invitation.");
          }
          accessToken = signUp.data.session?.access_token;
          if (!accessToken) {
            setNotice("Check your email to confirm your new account, then reopen this invitation link to join the organization.");
            return;
          }
        }

        const accepted = await api<{
          orgId?: string;
          user: { id: string; email: string; fullName: string };
        }>("/api/v1/auth/invite/accept", {
          method: "POST",
          token: accessToken,
          body: { token: inviteToken, fullName },
        });
        const linked = await api<{
          token: string;
          user: { id: string; email: string; fullName: string };
          organizations: { orgId: string; orgName: string; role: string }[];
        }>("/api/v1/auth/session", {
          method: "POST",
          token: accessToken,
          body: {},
        });
        setSession(linked.token, linked.user, linked.organizations);
        const targetOrg =
          (accepted.orgId && linked.organizations.find((o) => o.orgId === accepted.orgId)) ||
          linked.organizations[0];
        if (targetOrg) setOrgId(targetOrg.orgId);
        router.push(targetOrg ? `/app/${targetOrg.orgId}/dashboard` : "/onboarding");
        return;
      }

      const accepted = await api<{
        token: string;
        orgId?: string;
        user: { id: string; email: string; fullName: string };
        organizations: { orgId: string; orgName: string; role: string }[];
      }>("/api/v1/auth/invite/accept", {
        method: "POST",
        token: appToken || undefined,
        body: { token: inviteToken, fullName, password },
      });
      setSession(accepted.token, accepted.user, accepted.organizations);
      const targetOrg =
        (accepted.orgId && accepted.organizations.find((o) => o.orgId === accepted.orgId)) ||
        accepted.organizations[0];
      if (targetOrg) setOrgId(targetOrg.orgId);
      router.push(targetOrg ? `/app/${targetOrg.orgId}/dashboard` : "/onboarding");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not accept invitation");
    } finally {
      setBusy(false);
    }
  }

  const signInUrl = `/login?next=${encodeURIComponent(`/accept-invite?token=${inviteToken}`)}`;

  return (
    <div className="flex min-h-screen items-center justify-center bg-orbit px-4">
      <form onSubmit={onSubmit} className="panel w-full max-w-md space-y-3 p-8">
        <h1 className="font-display text-2xl font-bold">Accept invitation</h1>
        <p className="text-sm text-ink-mute">
          Use the email address that received this invitation. Existing LeadOrbit users keep their current account and password.
        </p>
        {error ? <ErrorBanner message={error} /> : null}
        {notice ? <p className="rounded-lg border border-electric/20 bg-electric-soft p-3 text-sm">{notice}</p> : null}
        <div>
          <label className="label" htmlFor="inviteEmail">Invited email</label>
          <input id="inviteEmail" className="field" name="email" type="email" required defaultValue={user?.email || ""} />
        </div>
        <div>
          <label className="label" htmlFor="inviteName">Full name (for new accounts)</label>
          <input id="inviteName" className="field" name="fullName" minLength={2} defaultValue={user?.fullName || ""} />
        </div>
        <div>
          <label className="label" htmlFor="invitePassword">Password (for new accounts only)</label>
          <input id="invitePassword" className="field" name="password" type="password" minLength={8} autoComplete="new-password" />
        </div>
        <button className="btn-primary mt-3 w-full" disabled={busy || !inviteToken}>
          {busy ? "Joining…" : "Join organization"}
        </button>
        <p className="text-center text-sm">
          Already have a LeadOrbit account?{" "}
          <Link href={signInUrl} className="font-semibold text-signal-dim">Sign in to accept</Link>
        </p>
      </form>
    </div>
  );
}
