"use client";

import { FormEvent, useEffect, useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { getSupabaseBrowserClient } from "@/lib/supabaseAuth";
import { ErrorBanner, PageHeader } from "@/components/ui";
import { SettingsNav } from "@/components/settings/SettingsNav";

export default function SecuritySettingsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token, logout } = useAuth();
  const [error, setError] = useState("");
  const [secret, setSecret] = useState("");
  const [uri, setUri] = useState("");
  const [factorId, setFactorId] = useState("");
  const [ok, setOk] = useState("");
  const [enabled, setEnabled] = useState(false);

  async function refreshStatus() {
    const supabase = await getSupabaseBrowserClient();
    if (supabase) {
      const factors = await supabase.auth.mfa.listFactors();
      setEnabled(Boolean(factors.data?.totp.some((factor) => factor.status === "verified")));
      return;
    }
    if (!token) return;
    const status = await api<{ enabled: boolean }>("/api/v1/auth/mfa/status", { token });
    setEnabled(status.enabled);
  }

  useEffect(() => {
    refreshStatus().catch(() => undefined);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [token]);

  async function enroll() {
    setError("");
    setOk("");
    try {
      const supabase = await getSupabaseBrowserClient();
      if (supabase) {
        const enrolled = await supabase.auth.mfa.enroll({ factorType: "totp" });
        if (enrolled.error || !enrolled.data) throw new Error("enroll failed");
        setFactorId(enrolled.data.id);
        setSecret(enrolled.data.totp.secret);
        setUri(enrolled.data.totp.uri);
        return;
      }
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
    const code = String(fd.get("code"));
    try {
      const supabase = await getSupabaseBrowserClient();
      if (supabase && factorId) {
        const challenge = await supabase.auth.mfa.challenge({ factorId });
        if (challenge.error || !challenge.data) throw new Error("challenge failed");
        const verified = await supabase.auth.mfa.verify({
          factorId,
          challengeId: challenge.data.id,
          code,
        });
        if (verified.error) throw new Error("verify failed");
      } else {
        await api("/api/v1/auth/mfa/confirm", { method: "POST", token, body: { code } });
      }
      setSecret("");
      setUri("");
      setFactorId("");
      setEnabled(true);
      setOk("Authenticator app is now required at sign-in.");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not confirm MFA");
    }
  }

  async function disable(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const fd = new FormData(e.currentTarget);
    const code = String(fd.get("code"));
    try {
      const supabase = await getSupabaseBrowserClient();
      if (supabase) {
        const factors = await supabase.auth.mfa.listFactors();
        const factor = factors.data?.totp.find((item) => item.status === "verified");
        if (!factor) throw new Error("missing factor");
        const challenge = await supabase.auth.mfa.challenge({ factorId: factor.id });
        if (challenge.error || !challenge.data) throw new Error("challenge failed");
        const verified = await supabase.auth.mfa.verify({
          factorId: factor.id,
          challengeId: challenge.data.id,
          code,
        });
        if (verified.error) throw new Error("verify failed");
        const removed = await supabase.auth.mfa.unenroll({ factorId: factor.id });
        if (removed.error) throw new Error("unenroll failed");
      } else {
        await api("/api/v1/auth/mfa/disable", { method: "POST", token, body: { code } });
      }
      setEnabled(false);
      setOk("Authenticator app is no longer required at sign-in.");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not disable MFA");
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
          {enabled ? (
            <>
              <p className="text-sm text-success">Authenticator app is enabled for this account.</p>
              <form onSubmit={disable} className="space-y-3">
                <input className="field" name="code" placeholder="6-digit code" required />
                <button className="btn-ghost">Disable MFA</button>
              </form>
            </>
          ) : (
            <button className="btn-primary" type="button" onClick={() => void enroll()}>
              Enroll MFA
            </button>
          )}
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
