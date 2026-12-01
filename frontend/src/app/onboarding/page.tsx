"use client";

import { FormEvent, useState } from "react";
import { useRouter } from "next/navigation";
import { RequireAuth } from "@/components/RequireAuth";
import { useAuth } from "@/lib/auth";
import { api, ApiError } from "@/lib/api";
import { ErrorBanner } from "@/components/ui";

export default function OnboardingPage() {
  return (
    <RequireAuth>
      <OnboardingForm />
    </RequireAuth>
  );
}

function OnboardingForm() {
  const { token, setOrgId, refresh } = useAuth();
  const router = useRouter();
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  async function onSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    const fd = new FormData(e.currentTarget);
    try {
      const org = await api<{ id: string }>("/api/v1/orgs", {
        method: "POST",
        token,
        body: { name: String(fd.get("name")) },
      });
      setOrgId(org.id);
      await refresh();
      router.push(`/app/${org.id}/dashboard`);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not create organization");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="flex min-h-screen items-center justify-center bg-orbit px-4">
      <form onSubmit={onSubmit} className="panel w-full max-w-md p-8">
        <h1 className="font-display text-3xl font-bold">Organization onboarding</h1>
        <p className="mt-2 text-sm text-ink-mute">
          Name the brokerage or project team that will own campaigns and leads.
        </p>
        {error ? <div className="mt-4"><ErrorBanner message={error} /></div> : null}
        <label className="label mt-6">Organization name</label>
        <input className="field" name="name" required minLength={2} />
        <button className="btn-primary mt-6 w-full" disabled={busy}>
          {busy ? "Saving…" : "Continue to dashboard"}
        </button>
      </form>
    </div>
  );
}
