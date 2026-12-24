"use client";

import { FormEvent, useEffect, useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { EmptyState, ErrorBanner, LoadingBlock, PageHeader } from "@/components/ui";
import { SettingsNav } from "@/components/settings/SettingsNav";

type Team = { id: string; name: string; memberIds: string[] };
type Member = { id: string; fullName: string; email: string };

export default function TeamsSettingsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [items, setItems] = useState<Team[] | null>(null);
  const [members, setMembers] = useState<Member[]>([]);
  const [error, setError] = useState("");

  async function load() {
    if (!token) return;
    const [teams, people] = await Promise.all([
      api<{ items: Team[] }>(`/api/v1/orgs/${orgId}/teams`, { token }),
      api<{ items: Member[] }>(`/api/v1/orgs/${orgId}/rbac/members`, { token }),
    ]);
    setItems(teams.items);
    setMembers(people.items);
  }

  useEffect(() => {
    load().catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load teams"));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, token]);

  async function create(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const fd = new FormData(form);
    try {
      await api(`/api/v1/orgs/${orgId}/teams`, {
        method: "POST",
        token,
        body: { name: String(fd.get("name")), memberIds: [] },
      });
      form.reset();
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not create team");
    }
  }

  async function toggle(team: Team, userId: string) {
    const next = team.memberIds.includes(userId)
      ? team.memberIds.filter((id) => id !== userId)
      : [...team.memberIds, userId];
    try {
      await api(`/api/v1/orgs/${orgId}/teams/${team.id}`, {
        method: "PUT",
        token,
        body: { name: team.name, memberIds: next },
      });
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not update team");
    }
  }

  return (
    <div>
      <PageHeader title="Teams" subtitle="Users can belong to more than one team. Team leaders see team leads." />
      <SettingsNav orgId={orgId} />
      {error ? <ErrorBanner message={error} /> : null}
      <form onSubmit={create} className="panel mb-6 flex flex-col gap-3 p-5 sm:flex-row">
        <input className="field" name="name" placeholder="Team name" required />
        <button className="btn-primary">Create team</button>
      </form>
      {!items ? (
        <LoadingBlock />
      ) : items.length === 0 ? (
        <EmptyState title="No teams yet" body="Create a team to scope sales managers to their people." />
      ) : (
        <div className="space-y-4">
          {items.map((team) => (
            <div key={team.id} className="panel p-5">
              <p className="font-medium">{team.name}</p>
              <p className="mb-3 text-sm text-slate-mute">{team.memberIds.length} members</p>
              <div className="grid gap-2 md:grid-cols-2">
                {members.map((member) => (
                  <label key={member.id} className="flex items-center gap-2 text-sm">
                    <input
                      type="checkbox"
                      checked={team.memberIds.includes(member.id)}
                      onChange={() => void toggle(team, member.id)}
                    />
                    <span>
                      {member.fullName} · {member.email}
                    </span>
                  </label>
                ))}
              </div>
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
