"use client";

import { FormEvent, useEffect, useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { getSupabaseBrowserClient } from "@/lib/supabaseAuth";
import { can, type AccessPayload } from "@/lib/permissions";
import { ErrorBanner, PageHeader } from "@/components/ui";
import { SettingsNav } from "@/components/settings/SettingsNav";
import { PasswordInput } from "@/components/auth/PasswordInput";
import { PasswordStrengthMeter } from "@/components/auth/PasswordStrengthMeter";

type Activity = { id: string; action: string; detail: string; createdAt: string };

export default function SecuritySettingsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token, logout, mfaEnrollmentRequired, refresh } = useAuth();
  const [error, setError] = useState("");
  const [secret, setSecret] = useState("");
  const [uri, setUri] = useState("");
  const [factorId, setFactorId] = useState("");
  const [ok, setOk] = useState("");
  const [enabled, setEnabled] = useState(false);
  const [policyRequired, setPolicyRequired] = useState(false);
  const [recoveryCodes, setRecoveryCodes] = useState<string[]>([]);
  const [remaining, setRemaining] = useState(0);
  const [activity, setActivity] = useState<Activity[]>([]);
  const [canManagePolicy, setCanManagePolicy] = useState(false);
  const [mfaPolicy, setMfaPolicy] = useState("optional");
  const [newPassword, setNewPassword] = useState("");

  async function refreshStatus() {
    const supabase = await getSupabaseBrowserClient();
    if (supabase) {
      const factors = await supabase.auth.mfa.listFactors();
      setEnabled(Boolean(factors.data?.totp.some((factor) => factor.status === "verified")));
    }
    if (!token) return;
    const status = await api<{
      enabled: boolean;
      recoveryCodesRemaining?: number;
      mfaRequiredByPolicy?: boolean;
    }>("/api/v1/auth/mfa/status", { token });
    if (!supabase) setEnabled(status.enabled);
    setRemaining(status.recoveryCodesRemaining || 0);
    setPolicyRequired(Boolean(status.mfaRequiredByPolicy));
  }

  async function loadActivity() {
    if (!token) return;
    const res = await api<{ items: Activity[] }>("/api/v1/auth/activity", { token });
    setActivity(res.items || []);
  }

  async function loadPolicy() {
    if (!token) return;
    const access = await api<AccessPayload>(`/api/v1/orgs/${orgId}/access`, { token });
    const allowed = can(access, "organization.security.manage");
    setCanManagePolicy(allowed);
    if (!allowed) return;
    const policy = await api<{ mfaPolicy: string }>(`/api/v1/orgs/${orgId}/security/mfa-policy`, { token });
    setMfaPolicy(policy.mfaPolicy || "optional");
  }

  useEffect(() => {
    refreshStatus().catch(() => undefined);
    loadActivity().catch(() => undefined);
    loadPolicy().catch(() => undefined);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [token, orgId]);

  async function enroll() {
    setError("");
    setOk("");
    setRecoveryCodes([]);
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
    setError("");
    setOk("");
    const fd = new FormData(e.currentTarget);
    const code = String(fd.get("code"));
    try {
      let generatedCodes: string[] = [];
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
        const rotated = await api<{ recoveryCodes: string[] }>("/api/v1/auth/mfa/recovery-codes", {
          method: "POST",
          token: verified.data.access_token || token,
          body: { code },
        });
        generatedCodes = rotated.recoveryCodes || [];
        setRecoveryCodes(generatedCodes);
      } else {
        const confirmed = await api<{ recoveryCodes?: string[] }>("/api/v1/auth/mfa/confirm", {
          method: "POST",
          token,
          body: { code },
        });
        generatedCodes = confirmed.recoveryCodes || [];
        setRecoveryCodes(generatedCodes);
      }
      setSecret("");
      setUri("");
      setFactorId("");
      setEnabled(true);
      setRemaining(generatedCodes.length);
      setOk("Authenticator app is now required at sign-in. Store the recovery codes now; they are shown once.");
      await Promise.all([refresh(), refreshStatus(), loadActivity(), loadPolicy()]);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not confirm MFA");
    }
  }

  async function disable(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setError("");
    setOk("");
    const fd = new FormData(e.currentTarget);
    const code = String(fd.get("code"));
    try {
      if (policyRequired) throw new ApiError(403, "Forbidden", "MFA is required for this account");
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
        await api("/api/v1/auth/mfa/disable", {
          method: "POST",
          token: verified.data.access_token || token,
          body: { code },
        }).catch(() => undefined);
      } else {
        await api("/api/v1/auth/mfa/disable", { method: "POST", token, body: { code } });
      }
      setEnabled(false);
      setRecoveryCodes([]);
      setRemaining(0);
      setOk("Authenticator app is no longer required at sign-in.");
      await refresh();
      await loadActivity();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not disable MFA");
    }
  }

  async function regenerateRecoveryCodes(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const code = String(new FormData(form).get("code") || "");
    setError("");
    setOk("");
    try {
      const res = await api<{ recoveryCodes: string[] }>("/api/v1/auth/mfa/recovery-codes", {
        method: "POST",
        token,
        body: { code },
      });
      setRecoveryCodes(res.recoveryCodes || []);
      setRemaining(res.recoveryCodes?.length || 0);
      form.reset();
      setOk("New recovery codes generated. Previous recovery codes are no longer valid.");
      await loadActivity();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not regenerate recovery codes");
    }
  }

  async function changePassword(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const fd = new FormData(e.currentTarget);
    setError("");
    setOk("");
    try {
      await api("/api/v1/auth/password/change", {
        method: "POST",
        token,
        body: {
          currentPassword: String(fd.get("currentPassword")),
          newPassword,
        },
      });
      setOk("Password updated. Other sessions were signed out.");
      setNewPassword("");
      await loadActivity();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not change password");
    }
  }

  async function savePolicy(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setError("");
    setOk("");
    try {
      await api(`/api/v1/orgs/${orgId}/security/mfa-policy`, {
        method: "PUT",
        token,
        body: { mfaPolicy },
      });
      setOk("Organization MFA policy saved.");
      await Promise.all([refreshStatus(), refresh(), loadActivity()]);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not save MFA policy");
    }
  }

  async function revokeAll() {
    setError("");
    setOk("");
    try {
      await api("/api/v1/auth/sessions/revoke-all", { method: "POST", token });
      await logout();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not revoke sessions");
    }
  }

  return (
    <div>
      <PageHeader title="Security" subtitle="Password, multi-factor authentication, and session revocation." />
      <SettingsNav orgId={orgId} />
      {error ? <ErrorBanner message={error} /> : null}
      {ok ? <p className="mb-4 text-sm text-success">{ok}</p> : null}
      {mfaEnrollmentRequired ? (
        <p className="mb-4 text-sm text-ink">
          This account must enroll an authenticator app before organization data can be opened.
        </p>
      ) : null}
      <div className="grid gap-4 lg:grid-cols-2">
        <div className="panel space-y-3 p-5">
          <h2 className="font-semibold">Authenticator app</h2>
          {enabled ? (
            <>
              <p className="text-sm text-success">Authenticator app is enabled for this account.</p>
              <p className="text-sm text-slate-mute">{remaining} unused recovery codes remain.</p>
              <form onSubmit={regenerateRecoveryCodes} className="space-y-2 border-t border-slate-line/70 pt-3">
                <input className="field" name="code" placeholder="6-digit code to regenerate recovery codes" required />
                <button className="btn-ghost">Regenerate recovery codes</button>
              </form>
              {policyRequired ? (
                <p className="text-sm text-slate-mute">MFA is required for this account and cannot be disabled.</p>
              ) : (
                <form onSubmit={disable} className="space-y-3">
                  <input className="field" name="code" placeholder="6-digit code" required />
                  <button className="btn-ghost">Disable MFA</button>
                </form>
              )}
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
          {recoveryCodes.length > 0 ? (
            <div className="rounded-xl border border-electric/20 bg-electric-soft p-3 text-sm">
              <p className="font-semibold">Recovery codes</p>
              <ul className="mt-2 font-mono">
                {recoveryCodes.map((code) => (
                  <li key={code}>{code}</li>
                ))}
              </ul>
            </div>
          ) : null}
        </div>
        <div className="panel space-y-3 p-5">
          <h2 className="font-semibold">Password</h2>
          <form onSubmit={changePassword} className="space-y-3">
            <div>
              <label className="label" htmlFor="currentPassword">
                Current password
              </label>
              <PasswordInput
                id="currentPassword"
                name="currentPassword"
                required
                autoComplete="current-password"
              />
            </div>
            <div>
              <label className="label" htmlFor="newPassword">
                New password
              </label>
              <PasswordInput
                id="newPassword"
                name="newPassword"
                minLength={8}
                required
                autoComplete="new-password"
                value={newPassword}
                onChange={(e) => setNewPassword(e.target.value)}
              />
            </div>
            <PasswordStrengthMeter password={newPassword} />
            <button className="btn-signal">Change password</button>
          </form>
        </div>
        <div className="panel space-y-3 p-5">
          <h2 className="font-semibold">Sessions</h2>
          <p className="text-sm text-slate-mute">Revoke every active session for this account, including this browser.</p>
          <button className="btn-ghost" type="button" onClick={() => void revokeAll()}>
            Sign out all sessions
          </button>
        </div>
        {canManagePolicy ? (
          <div className="panel space-y-3 p-5">
            <h2 className="font-semibold">Organization MFA policy</h2>
            <p className="text-sm text-slate-mute">
              Super Admin accounts always require MFA. This setting is enforced by the API.
            </p>
            <form onSubmit={savePolicy} className="space-y-3">
              <select className="field" value={mfaPolicy} onChange={(e) => setMfaPolicy(e.target.value)}>
                <option value="optional">Optional</option>
                <option value="admins">Required for owners and admins</option>
                <option value="all">Required for all members</option>
              </select>
              <button className="btn-primary">Save policy</button>
            </form>
          </div>
        ) : null}
        <div className="panel space-y-3 p-5 lg:col-span-2">
          <h2 className="font-semibold">Recent login activity</h2>
          {activity.length === 0 ? (
            <p className="text-sm text-slate-mute">No login activity recorded yet.</p>
          ) : (
            <ul className="space-y-2 text-sm">
              {activity.map((row) => (
                <li key={row.id}>
                  {row.createdAt} · {row.action} · {row.detail}
                </li>
              ))}
            </ul>
          )}
        </div>
      </div>
    </div>
  );
}
