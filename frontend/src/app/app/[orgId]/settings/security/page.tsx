"use client";

import { FormEvent, useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { ErrorBanner, PageHeader } from "@/components/ui";
import { SettingsNav } from "@/components/settings/SettingsNav";

export default function SecuritySettingsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token, logout } = useAuth();
  const [error, setError] = useState("");
  const [secret, setSecret] = useState("");
  const [uri, setUri] = useState("");
  const [ok, setOk] = useState("");

  async function enroll() {
    setError("");
    try {
      const res = await api<{ secret: string; otpauthUri: string }>("/api/v1/auth/mfa/enroll", {
        method: "POST",
        token,
      });
      setSecret(res.secret);
      setUri(res.otpauthUri);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not start MFA enrollment");
    }
  }

  async function confirm(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const fd = new FormData(e.currentTarget);
    try {
      await api("/api/v1/auth/mfa/confirm", { method: "POST", token, body: { code: String(fd.get("code")) } });
      setOk("Authenticator app is now required at sign-in.");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not confirm MFA");
    }
  }

  async function revokeAll() {
    try {
      await api("/api/v1/auth/sessions/revoke-all", { method: "POST", token });
      logout();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not revoke sessions");
    }
  }

  return (
    <div>
      <PageHeader title="Security" subtitle="Multi-factor authentication and session revocation." />
      <SettingsNav orgId={orgId} />
      {error ? <ErrorBanner message={error} /> : null}
      {ok ? <p className="mb-4 text-sm text-success">{ok}</p> : null}
      <div className="grid gap-4 lg:grid-cols-2">
        <div className="panel space-y-3 p-5">
          <h2 className="font-semibold">Authenticator app</h2>
          <button className="btn-primary" type="button" onClick={() => void enroll()}>
            Enroll MFA
          </button>
          {secret ? (
            <form onSubmit={confirm} className="space-y-3">
              <p className="break-all text-xs text-slate-mute">{uri}</p>
              <p className="font-mono text-sm">{secret}</p>
              <input className="field" name="code" placeholder="6-digit code" required />
              <button className="btn-signal">Confirm MFA</button>
            </form>
          ) : null}
        </div>
        <div className="panel space-y-3 p-5">
          <h2 className="font-semibold">Sessions</h2>
          <p className="text-sm text-slate-mute">Revoke every active session for this account, including this browser.</p>
          <button className="btn-ghost" type="button" onClick={() => void revokeAll()}>
            Sign out all sessions
          </button>
        </div>
      </div>
    </div>
  );
}
