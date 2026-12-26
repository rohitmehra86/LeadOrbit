"use client";

import Link from "next/link";
import { FormEvent, Suspense, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { ArrowRight, CheckCircle2 } from "lucide-react";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { ErrorBanner } from "@/components/ui";
import { AuthLayout } from "@/components/auth/AuthLayout";
import { PasswordInput } from "@/components/auth/PasswordInput";
import { SessionCheckScreen } from "@/components/auth/SessionCheckScreen";

export default function AcceptInvitePage() {
  return (
    <Suspense fallback={<SessionCheckScreen label="Loading invitation…" />}>
      <AcceptForm />
    </Suspense>
  );
}

function AcceptForm() {
  const search = useSearchParams();
  const router = useRouter();
  const { token: appToken, user, setSession, setOrgId } = useAuth();
  const inviteToken = search.get("token") || "";
  const [error, setError] = useState(inviteToken ? "" : "Missing invitation token.");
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
            throw new ApiError(
              400,
              "Bad Request",
              "Enter your invited email, full name, and a password of at least 8 characters.",
            );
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
            throw new ApiError(
              409,
              "Account exists or signup failed",
              "This email may already have a LeadOrbit account. Sign in with that account to accept the invitation.",
            );
          }
          accessToken = signUp.data.session?.access_token;
          if (!accessToken) {
            setNotice(
              "Check your email to confirm your new account, then reopen this invitation link to join the organization.",
            );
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
        router.replace(targetOrg ? `/app/${targetOrg.orgId}/dashboard` : "/onboarding");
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
      router.replace(targetOrg ? `/app/${targetOrg.orgId}/dashboard` : "/onboarding");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not accept invitation.");
    } finally {
      setBusy(false);
    }
  }

  const signInUrl = `/login?next=${encodeURIComponent(`/accept-invite?token=${inviteToken}`)}`;

  return (
    <AuthLayout
      title="Accept organization invite"
      subtitle="Join your team workspace using the email address that received this invitation."
      footer={
        <>
          Already have a LeadOrbit account?{" "}
          <Link href={signInUrl} className="font-semibold text-electric hover:text-electric-dim">
            Sign in to accept
          </Link>
        </>
      }
    >
      {user ? (
        <div className="mb-4 rounded-lg border border-electric/20 bg-electric-soft px-3.5 py-2.5 text-xs text-ink">
          Signed in as <span className="font-semibold">{user.email}</span>
        </div>
      ) : null}
      {error ? <ErrorBanner message={error} /> : null}
      {notice ? (
        <div
          role="status"
          className="mb-4 flex items-start gap-2.5 rounded-lg border border-success/25 bg-success-soft px-3.5 py-3 text-sm text-success"
        >
          <CheckCircle2 className="mt-0.5 size-4 shrink-0" aria-hidden />
          <span>{notice}</span>
        </div>
      ) : null}

      <form onSubmit={onSubmit} className="space-y-4">
        <div>
          <label className="label" htmlFor="inviteEmail">
            Invited email
          </label>
          <input
            id="inviteEmail"
            className="field"
            name="email"
            type="email"
            placeholder="name@company.com"
            required
            defaultValue={user?.email || ""}
          />
        </div>
        <div>
          <label className="label" htmlFor="inviteName">
            Full name (new accounts)
          </label>
          <input
            id="inviteName"
            className="field"
            name="fullName"
            placeholder="Your full name"
            minLength={2}
            defaultValue={user?.fullName || ""}
          />
        </div>
        <div>
          <label className="label" htmlFor="invitePassword">
            Password (new accounts only)
          </label>
          <PasswordInput
            id="invitePassword"
            name="password"
            placeholder="Minimum 8 characters"
            minLength={8}
            autoComplete="new-password"
          />
        </div>
        <button className="btn-signal h-11 w-full" disabled={busy || !inviteToken}>
          {busy ? (
            "Joining workspace…"
          ) : (
            <>
              Join organization
              <ArrowRight className="size-4" aria-hidden />
            </>
          )}
        </button>
      </form>
    </AuthLayout>
  );
}
