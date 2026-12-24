"use client";

import { FormEvent, useEffect, useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { ErrorBanner, LoadingBlock, PageHeader } from "@/components/ui";
import { SettingsNav } from "@/components/settings/SettingsNav";

type Role = {
  id: string;
  name: string;
  code: string;
  systemRole: boolean;
  leadScope: string;
  permissions: string[];
};

type Permission = { code: string; module: string; label: string; sensitive: boolean };

export default function RolesSettingsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [roles, setRoles] = useState<Role[] | null>(null);
  const [catalog, setCatalog] = useState<Permission[]>([]);
  const [selected, setSelected] = useState<Role | null>(null);
  const [error, setError] = useState("");

  async function load() {
    if (!token) return;
    const [roleRes, permRes] = await Promise.all([
      api<{ items: Role[] }>(`/api/v1/orgs/${orgId}/roles`, { token }),
      api<{ items: Permission[] }>(`/api/v1/orgs/${orgId}/permissions`, { token }),
    ]);
    setRoles(roleRes.items);
    setCatalog(permRes.items);
    setSelected(roleRes.items[0] || null);
  }

  useEffect(() => {
    load().catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load roles"));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, token]);

  async function createRole(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const fd = new FormData(e.currentTarget);
    try {
      await api(`/api/v1/orgs/${orgId}/roles`, {
        method: "POST",
        token,
        body: {
          name: String(fd.get("name")),
          leadScope: String(fd.get("leadScope")),
          permissions: ["organization.view", "leads.view", "leads.view_assigned"],
        },
      });
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not create role");
    }
  }

  async function saveSelected() {
    if (!selected || !token) return;
    try {
      await api(`/api/v1/orgs/${orgId}/roles/${selected.id}`, {
        method: "PUT",
        token,
        body: {
          name: selected.name,
          leadScope: selected.leadScope,
          permissions: selected.permissions,
        },
      });
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not save role");
    }
  }

  return (
    <div>
      <PageHeader title="Roles" subtitle="Default templates and custom roles. Permissions decide access." />
      <SettingsNav orgId={orgId} />
      {error ? <ErrorBanner message={error} /> : null}
      <form onSubmit={createRole} className="panel mb-6 grid gap-3 p-5 md:grid-cols-[1fr_220px_auto]">
        <input className="field" name="name" placeholder="Custom role name" required />
        <select className="field" name="leadScope" defaultValue="ASSIGNED_ONLY">
          <option value="ALL_ORGANIZATION">All organization</option>
          <option value="ASSIGNED_TEAM">Assigned team</option>
          <option value="ASSIGNED_ONLY">Assigned only</option>
          <option value="CREATED_BY_ME">Created by me</option>
          <option value="EXPLICITLY_SHARED">Explicitly shared</option>
        </select>
        <button className="btn-primary">Create custom role</button>
      </form>
      {!roles ? (
        <LoadingBlock />
      ) : (
        <div className="grid gap-4 lg:grid-cols-[240px_1fr]">
          <div className="panel p-3">
            {roles.map((role) => (
              <button
                key={role.id}
                type="button"
                className={`mb-1 w-full rounded-lg px-3 py-2 text-left text-sm ${selected?.id === role.id ? "bg-electric-soft" : ""}`}
                onClick={() => setSelected(role)}
              >
                {role.name}
              </button>
            ))}
          </div>
          {selected ? (
            <div className="panel space-y-4 p-5">
              <p className="text-sm text-slate-mute">
                {selected.systemRole ? "System template." : "Custom role."}
              </p>
              {selected.code !== "organization_owner" ? (
                <div>
                  <label className="label">Lead scope</label>
                  <select
                    className="field"
                    value={selected.leadScope}
                    onChange={(e) => setSelected({ ...selected, leadScope: e.target.value })}
                  >
                    <option value="ALL_ORGANIZATION">All organization</option>
                    <option value="ASSIGNED_TEAM">Assigned team</option>
                    <option value="ASSIGNED_ONLY">Assigned only</option>
                    <option value="CREATED_BY_ME">Created by me</option>
                    <option value="EXPLICITLY_SHARED">Explicitly shared</option>
                  </select>
                </div>
              ) : (
                <p className="text-sm text-slate-mute">Scope: {selected.leadScope}.</p>
              )}
              <div className="grid gap-2 md:grid-cols-2">
                {catalog.map((perm) => (
                  <label key={perm.code} className="flex items-start gap-2 text-sm">
                    <input
                      type="checkbox"
                      checked={selected.permissions.includes(perm.code)}
                      disabled={selected.code === "organization_owner"}
                      onChange={(e) => {
                        const next = new Set(selected.permissions);
                        if (e.target.checked) next.add(perm.code);
                        else next.delete(perm.code);
                        setSelected({ ...selected, permissions: [...next] });
                      }}
                    />
                    <span>
                      {perm.label}
                      {perm.sensitive ? <span className="ml-1 text-xs text-warn">Sensitive</span> : null}
                    </span>
                  </label>
                ))}
              </div>
              {selected.code !== "organization_owner" ? (
                <button className="btn-primary" type="button" onClick={() => void saveSelected()}>
                  Save permissions
                </button>
              ) : null}
            </div>
          ) : null}
        </div>
      )}
    </div>
  );
}
