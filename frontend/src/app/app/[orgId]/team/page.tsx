"use client";

import { FormEvent, useEffect, useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { EmptyState, ErrorBanner, LoadingBlock, PageHeader } from "@/components/ui";

type Member = { id: string; email: string; fullName: string; role: string };

export default function TeamPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [items, setItems] = useState<Member[] | null>(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  async function load() {
    if (!token) return;
    const res = await api<{ items: Member[] }>(`/api/v1/orgs/${orgId}/members`, { token });
    setItems(res.items);
  }

  useEffect(() => {
    load().catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load team"));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, token]);

  async function invite(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    const fd = new FormData(e.currentTarget);
    try {
      await api(`/api/v1/orgs/${orgId}/members`, {
        method: "POST",
        token,
        body: { email: String(fd.get("email")), role: String(fd.get("role")) },
      });
      e.currentTarget.reset();
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Invite failed");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div>
      <PageHeader
        title="Team and agents"
        subtitle="Owners and admins can add registered users as agents. Agents can work leads and prepare launches."
      />
      {error ? <ErrorBanner message={error} /> : null}

      <form onSubmit={invite} className="panel mb-6 grid gap-3 p-5 md:grid-cols-[1fr_160px_auto]">
        <div>
          <label className="label">Member email (must already have an account)</label>
          <input className="field" name="email" type="email" required />
        </div>
        <div>
          <label className="label">Role</label>
          <select className="field" name="role" defaultValue="agent">
            <option value="agent">Agent</option>
            <option value="admin">Admin</option>
          </select>
        </div>
        <div className="flex items-end">
          <button className="btn-primary" disabled={busy}>{busy ? "Adding…" : "Add member"}</button>
        </div>
      </form>

      {items === null ? (
        <LoadingBlock />
      ) : items.length === 0 ? (
        <EmptyState title="No members" body="Unexpected — owners should appear after registration." />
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
    </div>
  );
}
