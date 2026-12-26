"use client";

import { FormEvent, useEffect, useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { EmptyState, ErrorBanner, LoadingBlock, PageHeader } from "@/components/ui";

type Member = { id: string; email: string; fullName: string; role: string };
type Invitation = {
  id: string;
  email: string;
  role: string;
  status: "pending" | "accepted" | "revoked" | "expired" | string;
  expiresAt: string;
  createdAt: string;
};

export default function TeamPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [items, setItems] = useState<Member[] | null>(null);
  const [invitations, setInvitations] = useState<Invitation[] | null>(null);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);
  const [actionId, setActionId] = useState("");

  async function load() {
    if (!token) return;
    const [members, invites] = await Promise.all([
      api<{ items: Member[] }>(`/api/v1/orgs/${orgId}/members`, { token }),
      api<{ items: Invitation[] }>(`/api/v1/orgs/${orgId}/invitations`, { token }),
    ]);
    setItems(members.items);
    setInvitations(invites.items);
  }

  useEffect(() => {
    load().catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load organization members"));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, token]);

  async function invite(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    setNotice("");
    const form = e.currentTarget;
    const fd = new FormData(form);
    try {
      const result = await api<{ delivered?: boolean; acceptUrl?: string }>(
        `/api/v1/orgs/${orgId}/invitations`,
        {
          method: "POST",
          token,
          body: { email: String(fd.get("email")), role: String(fd.get("role")) },
        },
      );
      form.reset();
      setNotice(
        result.delivered
          ? "Invitation email sent."
          : result.acceptUrl
            ? `Invitation created. Email is not configured; share this link securely: ${result.acceptUrl}`
            : "Invitation created.",
      );
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Invitation failed");
    } finally {
      setBusy(false);
    }
  }

  async function resend(invitationId: string) {
    setActionId(invitationId);
    setError("");
    setNotice("");
    try {
      const result = await api<{ delivered?: boolean; acceptUrl?: string }>(
        `/api/v1/orgs/${orgId}/invitations/${invitationId}/resend`,
        { method: "POST", token, body: {} },
      );
      setNotice(
        result.delivered
          ? "Invitation resent."
          : result.acceptUrl
            ? `Invitation renewed. Email is not configured; share this link securely: ${result.acceptUrl}`
            : "Invitation renewed.",
      );
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not resend invitation");
    } finally {
      setActionId("");
    }
  }

  async function revoke(invitationId: string) {
    setActionId(invitationId);
    setError("");
    setNotice("");
    try {
      await api(`/api/v1/orgs/${orgId}/invitations/${invitationId}`, {
        method: "DELETE",
        token,
      });
      setNotice("Invitation revoked.");
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not revoke invitation");
    } finally {
      setActionId("");
    }
  }

  return (
    <div>
      <PageHeader
        title="Members and teams"
        subtitle="Invite people to your organization, assign their role, and organize members into teams."
      />
      {error ? <ErrorBanner message={error} /> : null}
      {notice ? <p className="mb-4 rounded-lg border border-electric/20 bg-electric-soft px-4 py-3 text-sm">{notice}</p> : null}

      <form onSubmit={invite} className="panel mb-6 grid gap-3 p-5 md:grid-cols-[1fr_220px_auto]">
        <div>
          <label className="label">Email address</label>
          <input className="field" name="email" type="email" required maxLength={254} />
        </div>
        <div>
          <label className="label">Organization role</label>
          <select className="field" name="role" defaultValue="sales_executive">
            <option value="sales_executive">Sales Executive / Member</option>
            <option value="marketing_manager">Marketing Manager</option>
            <option value="sales_manager">Sales Manager</option>
            <option value="crm_manager">CRM / Lead Manager</option>
            <option value="analyst">Analyst / Viewer</option>
            <option value="organization_admin">Admin</option>
          </select>
        </div>
        <div className="flex items-end">
          <button className="btn-primary" disabled={busy}>{busy ? "Sending…" : "Send invitation"}</button>
        </div>
        <p className="text-xs text-ink-mute md:col-span-3">
          Existing LeadOrbit users accept with their current account. New users create an account with the invited email.
        </p>
      </form>

      <section className="mb-6">
        <h2 className="mb-3 text-lg font-semibold">Organization members</h2>
        {items === null ? (
          <LoadingBlock />
        ) : items.length === 0 ? (
          <EmptyState title="No members" body="The organization owner should appear after registration." />
        ) : (
          <div className="panel overflow-hidden">
            <ul className="divide-y divide-ink/10">
              {items.map((m) => (
                <li key={m.id} className="flex items-center justify-between px-5 py-4">
                  <div>
                    <p className="font-medium">{m.fullName}</p>
                    <p className="text-sm text-ink-mute">{m.email}</p>
                  </div>
                  <span className="rounded-full bg-mist px-3 py-1 text-xs font-semibold uppercase tracking-wide">
                    {m.role}
                  </span>
                </li>
              ))}
            </ul>
          </div>
        )}
      </section>

      <section>
        <h2 className="mb-3 text-lg font-semibold">Invitations</h2>
        {invitations === null ? (
          <LoadingBlock />
        ) : invitations.length === 0 ? (
          <EmptyState title="No invitations yet" body="Invitations you send will appear here." />
        ) : (
          <div className="panel overflow-hidden">
            <ul className="divide-y divide-ink/10">
              {invitations.map((item) => (
                <li key={item.id} className="flex flex-col gap-3 px-5 py-4 md:flex-row md:items-center md:justify-between">
                  <div className="min-w-0">
                    <p className="truncate font-medium">{item.email}</p>
                    <p className="text-xs text-ink-mute">
                      {item.role.replaceAll("_", " ")} · {item.status} · expires {new Date(item.expiresAt).toLocaleDateString()}
                    </p>
                  </div>
                  {item.status === "pending" || item.status === "expired" ? (
                    <div className="flex shrink-0 gap-2">
                      <button type="button" className="btn-ghost" disabled={Boolean(actionId)} onClick={() => void resend(item.id)}>
                        {actionId === item.id ? "Working…" : "Resend"}
                      </button>
                      {item.status === "pending" ? (
                        <button type="button" className="btn-ghost" disabled={Boolean(actionId)} onClick={() => void revoke(item.id)}>
                          Revoke
                        </button>
                      ) : null}
                    </div>
                  ) : null}
                </li>
              ))}
            </ul>
          </div>
        )}
      </section>
    </div>
  );
}
