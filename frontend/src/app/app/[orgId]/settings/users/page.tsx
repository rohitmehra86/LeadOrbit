"use client";

import { FormEvent, useEffect, useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { type AccessPayload } from "@/lib/permissions";
import { EmptyState, ErrorBanner, LoadingBlock, PageHeader } from "@/components/ui";
import { SettingsNav } from "@/components/settings/SettingsNav";

type Member = {
  id: string;
  email: string;
  fullName: string;
  roleName?: string;
  roleCode?: string;
  status: string;
  lastLoginAt?: string | null;
  createdAt?: string | null;
};

type Role = { id: string; name: string; code: string };

export default function UsersSettingsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token, user, refresh } = useAuth();
  const [items, setItems] = useState<Member[] | null>(null);
  const [roles, setRoles] = useState<Role[]>([]);
  const [access, setAccess] = useState<AccessPayload | null>(null);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [busy, setBusy] = useState(false);

  async function load() {
    if (!token) return;
    const [members, roleRes, accessRes] = await Promise.all([
      api<{ items: Member[] }>(`/api/v1/orgs/${orgId}/rbac/members`, { token }),
      api<{ items: Role[] }>(`/api/v1/orgs/${orgId}/roles`, { token }),
      api<AccessPayload>(`/api/v1/orgs/${orgId}/access`, { token }).catch(() => null),
    ]);
    setItems(members.items);
    setRoles(roleRes.items);
    setAccess(accessRes);
  }

  useEffect(() => {
    load().catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load users"));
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
      const res = await api<{ delivered?: boolean; acceptUrl?: string }>(
        `/api/v1/orgs/${orgId}/invitations`,
        {
          method: "POST",
          token,
          body: { email: String(fd.get("email")), role: String(fd.get("role")) },
        },
      );
      form.reset();
      setNotice(
        res.delivered
          ? "Invitation sent."
          : res.acceptUrl
            ? `Invitation created. Share link securely: ${res.acceptUrl}`
            : "Invitation created.",
      );
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Invite failed");
    } finally {
      setBusy(false);
    }
  }

  async function patch(userId: string, body: Record<string, string>) {
    setError("");
    setNotice("");
    try {
      await api(`/api/v1/orgs/${orgId}/rbac/members/${userId}`, { method: "PUT", token, body });
      setNotice("Member updated.");
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Update failed");
    }
  }

  async function transferOwnership(member: Member) {
    if (
      !window.confirm(
        `Transfer organization ownership to ${member.fullName} (${member.email})? Your role will change to Organization Admin.`,
      )
    ) {
      return;
    }
    setError("");
    setNotice("");
    try {
      await api(`/api/v1/orgs/${orgId}/ownership/transfer`, {
        method: "POST",
        token,
        body: { newOwnerUserId: member.id },
      });
      setNotice(`Ownership transferred to ${member.fullName}.`);
      await Promise.all([load(), refresh()]);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Ownership transfer failed");
    }
  }

  return (
    <div>
      <PageHeader title="Users" subtitle="Invite people, assign roles, transfer ownership, and manage membership." />
      <SettingsNav orgId={orgId} />
      {error ? <ErrorBanner message={error} /> : null}
      {notice ? <p className="mb-4 rounded-lg border border-electric/20 bg-electric-soft px-4 py-3 text-sm">{notice}</p> : null}
      <form onSubmit={invite} className="panel mb-6 grid gap-3 p-5 md:grid-cols-[1fr_220px_auto]">
        <div>
          <label className="label">Email</label>
          <input className="field" name="email" type="email" required />
        </div>
        <div>
          <label className="label">Role</label>
          <select className="field" name="role" defaultValue="sales_executive">
            <option value="organization_admin">Organization Admin</option>
            <option value="marketing_manager">Marketing Manager</option>
            <option value="crm_manager">CRM Manager</option>
            <option value="sales_manager">Sales Manager</option>
            <option value="sales_executive">Sales Executive</option>
            <option value="analyst">Analyst</option>
          </select>
        </div>
        <div className="flex items-end">
          <button className="btn-primary" disabled={busy}>
            {busy ? "Inviting…" : "Invite"}
          </button>
        </div>
      </form>
      {items === null ? (
        <LoadingBlock />
      ) : items.length === 0 ? (
        <EmptyState title="No members" body="Invite the first teammate to this organization." />
      ) : (
        <div className="panel overflow-x-auto">
          <table className="min-w-full text-left text-sm">
            <thead className="border-b border-slate-line text-xs uppercase tracking-wide text-slate-mute">
              <tr>
                <th className="px-4 py-3">Name</th>
                <th className="px-4 py-3">Email</th>
                <th className="px-4 py-3">Role</th>
                <th className="px-4 py-3">Status</th>
                <th className="px-4 py-3">Last login</th>
                <th className="px-4 py-3">Actions</th>
              </tr>
            </thead>
            <tbody>
              {items.map((m) => (
                <tr key={m.id} className="border-b border-slate-line/70">
                  <td className="px-4 py-3 font-medium">{m.fullName}</td>
                  <td className="px-4 py-3">{m.email}</td>
                  <td className="px-4 py-3">
                    <select
                      className="field min-w-[220px]"
                      defaultValue={roles.find((r) => r.code === m.roleCode)?.id || ""}
                      onChange={(e) => void patch(m.id, { roleId: e.target.value })}
                    >
                      {roles.map((r) => (
                        <option key={r.id} value={r.id}>
                          {r.name}
                        </option>
                      ))}
                    </select>
                  </td>
                  <td className="px-4 py-3">{m.status}</td>
                  <td className="px-4 py-3">{m.lastLoginAt || "—"}</td>
                  <td className="px-4 py-3">
                    {m.status === "active" ? (
                      <button className="btn-ghost" type="button" onClick={() => void patch(m.id, { status: "deactivated" })}>
                        Deactivate
                      </button>
                    ) : (
                      <button className="btn-ghost" type="button" onClick={() => void patch(m.id, { status: "active" })}>
                        Reactivate
                      </button>
                    )}
                    <button
                      className="btn-ghost"
                      type="button"
                      onClick={() => {
                        setError("");
                        setNotice("");
                        void api(`/api/v1/orgs/${orgId}/rbac/members/${m.id}`, { method: "DELETE", token })
                          .then(() => {
                            setNotice("Member removed.");
                            return load();
                          })
                          .catch((err) => setError(err instanceof ApiError ? err.message : "Remove failed"));
                      }}
                    >
                      Remove
                    </button>
                    {access?.owner && m.status === "active" && m.id !== user?.id && m.roleCode !== "organization_owner" ? (
                      <button
                        className="btn-ghost"
                        type="button"
                        onClick={() => void transferOwnership(m)}
                      >
                        Make owner
                      </button>
                    ) : null}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  );
}
