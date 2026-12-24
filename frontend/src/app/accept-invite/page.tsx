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
  const { setSession } = useAuth();
  const token = search.get("token") || "";
  const [error, setError] = useState(token ? "" : "Missing invite token");
  const [busy, setBusy] = useState(false);

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    const fd = new FormData(e.currentTarget);
    try {
      const res = await api<{
        token: string;
        user: { id: string; email: string; fullName: string };
        organizations: { orgId: string; orgName: string; role: string }[];
      }>("/api/v1/auth/invite/accept", {
        method: "POST",
        body: {
          token,
          fullName: String(fd.get("fullName")),
          password: String(fd.get("password")),
        },
      });
      const { getSupabaseBrowserClient } = await import("@/lib/supabaseAuth");
      const supabase = await getSupabaseBrowserClient();
      if (supabase) {
        const signed = await supabase.auth.signInWithPassword({
          email: res.user.email,
          password: String(fd.get("password")),
        });
        if (signed.error || !signed.data.session) {
          throw new ApiError(401, "Unauthorized", "Invite accepted. Sign in to continue.");
        }
        const linked = await api<{
          token: string;
          user: { id: string; email: string; fullName: string };
          organizations: { orgId: string; orgName: string; role: string }[];
        }>("/api/v1/auth/session", { method: "POST", token: signed.data.session.access_token, body: {} });
        setSession(linked.token, linked.user, linked.organizations);
        const orgId = linked.organizations[0]?.orgId;
        router.push(orgId ? `/app/${orgId}/dashboard` : "/onboarding");
        return;
      }
      setSession(res.token, res.user, res.organizations);
      const orgId = res.organizations[0]?.orgId;
      router.push(orgId ? `/app/${orgId}/dashboard` : "/onboarding");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Invite accept failed");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="flex min-h-screen items-center justify-center bg-orbit px-4">
      <form onSubmit={onSubmit} className="panel w-full max-w-md p-8">
        <h1 className="font-display text-2xl font-bold">Accept invitation</h1>
        <p className="mt-2 text-sm text-ink-mute">Create your password to join the organization.</p>
        {error ? (
          <div className="mt-4">
            <ErrorBanner message={error} />
          </div>
        ) : null}
        <label className="label mt-6">Full name</label>
        <input className="field" name="fullName" required minLength={2} />
        <label className="label mt-3">Password</label>
        <input className="field" name="password" type="password" required minLength={8} />
        <button className="btn-primary mt-6 w-full" disabled={busy || !token}>
          {busy ? "Joining…" : "Join organization"}
        </button>
        <p className="mt-4 text-center text-sm">
          <Link href="/login" className="font-semibold text-signal-dim">
            Sign in
          </Link>
        </p>
      </form>
    </div>
  );
}
