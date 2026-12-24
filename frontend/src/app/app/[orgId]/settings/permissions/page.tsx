"use client";

import { useEffect, useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { ErrorBanner, LoadingBlock, PageHeader } from "@/components/ui";
import { SettingsNav } from "@/components/settings/SettingsNav";

type Permission = { code: string; module: string; label: string; sensitive: boolean };

export default function PermissionsSettingsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [items, setItems] = useState<Permission[] | null>(null);
  const [error, setError] = useState("");

  useEffect(() => {
    if (!token) return;
    api<{ items: Permission[] }>(`/api/v1/orgs/${orgId}/permissions`, { token })
      .then((r) => setItems(r.items))
      .catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load permissions"));
  }, [orgId, token]);

  const grouped = (items || []).reduce<Record<string, Permission[]>>((acc, item) => {
    acc[item.module] = acc[item.module] || [];
    acc[item.module].push(item);
    return acc;
  }, {});

  return (
    <div>
      <PageHeader title="Permissions" subtitle="The catalog used by roles. Sensitive actions are marked." />
      <SettingsNav orgId={orgId} />
      {error ? <ErrorBanner message={error} /> : null}
      {!items ? (
        <LoadingBlock />
      ) : (
        <div className="grid gap-4 md:grid-cols-2">
          {Object.entries(grouped).map(([module, perms]) => (
            <div key={module} className="panel p-5">
              <h2 className="mb-3 text-sm font-semibold uppercase tracking-wide text-slate-mute">{module}</h2>
              <ul className="space-y-2 text-sm">
                {perms.map((p) => (
                  <li key={p.code}>
                    <span className="font-medium">{p.label}</span>
                    <span className="ml-2 font-mono text-xs text-slate-mute">{p.code}</span>
                    {p.sensitive ? <span className="ml-2 text-xs text-warn">Sensitive</span> : null}
                  </li>
                ))}
              </ul>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
