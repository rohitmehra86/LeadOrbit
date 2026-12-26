"use client";

import { FormEvent, useEffect, useState } from "react";
import { useParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { EmptyState, ErrorBanner, LoadingBlock, PageHeader } from "@/components/ui";
import { SettingsNav } from "@/components/settings/SettingsNav";

type Team = { id: string; name: string; memberIds: string[]; managerUserId?: string | null };
type Member = { id: string; fullName: string; email: string };

export default function TeamsSettingsPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [items, setItems] = useState<Team[] | null>(null);
  const [members, setMembers] = useState<Member[]>([]);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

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
    setError("");
    setNotice("");
    const form = e.currentTarget;
    const fd = new FormData(form);
    const managerUserId = String(fd.get("managerUserId") || "");
    try {
      await api(`/api/v1/orgs/${orgId}/teams`, {
        method: "POST",
        token,
        body: {
          name: String(fd.get("name")),
          memberIds: managerUserId ? [managerUserId] : [],
          managerUserId,
        },
      });
      form.reset();
      setNotice("Team created.");
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not create team");
    }
  }

  async function toggle(team: Team, userId: string) {
    setError("");
    setNotice("");
    const next = team.memberIds.includes(userId)
      ? team.memberIds.filter((id) => id !== userId)
      : [...team.memberIds, userId];
    try {
      await api(`/api/v1/orgs/${orgId}/teams/${team.id}`, {
        method: "PUT",
        token,
        body: { name: team.name, memberIds: next },
      });
      setNotice("Team members updated.");
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not update team");
    }
  }

  async function rename(team: Team, e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setError("");
    setNotice("");
    const name = String(new FormData(e.currentTarget).get("name") || "").trim();
    if (name.length < 2) {
      setError("Team name must contain at least 2 characters.");
      return;
    }
    try {
      await api(`/api/v1/orgs/${orgId}/teams/${team.id}`, {
        method: "PUT",
        token,
        body: { name },
      });
      setNotice("Team renamed.");
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not rename team");
    }
  }

  async function removeTeam(team: Team) {
    if (!window.confirm(`Delete the team “${team.name}”? Members will remain in the organization.`)) return;
    setError("");
    setNotice("");
    try {
      await api(`/api/v1/orgs/${orgId}/teams/${team.id}`, {
        method: "DELETE",
        token,
      });
      setNotice("Team deleted. Organization members and their access were not removed.");
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not delete team");
    }
  }

  async function setManager(team: Team, managerUserId: string) {
    setError("");
    setNotice("");
    try {
      await api(`/api/v1/orgs/${orgId}/teams/${team.id}`, {
        method: "PUT",
        token,
        body: { name: team.name, managerUserId },
      });
      setNotice(managerUserId ? "Team manager updated." : "Team manager removed.");
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not update team manager");
    }
  }

  return (
    <div>
      <PageHeader title="Teams" subtitle="Group people within an organization and assign one team manager. Team membership never crosses organizations." />
      <SettingsNav orgId={orgId} />
      {error ? <ErrorBanner message={error} /> : null}
      {notice ? <p className="mb-4 text-sm text-success">{notice}</p> : null}
      <form onSubmit={create} className="panel mb-6 grid gap-3 p-5 md:grid-cols-[1fr_1fr_auto]">
        <input className="field" name="name" placeholder="Team name" required />
        <select className="field" name="managerUserId" defaultValue="">
          <option value="">No team manager</option>
          {members.map((member) => (
            <option key={member.id} value={member.id}>{member.fullName} · {member.email}</option>
          ))}
        </select>
        <button className="btn-primary">Create team</button>
      </form>
      {!items ? (
        <LoadingBlock />
      ) : items.length === 0 ? (
        <EmptyState title="No teams yet" body="Create an optional team for Marketing, Sales, Operations or Creative." />
      ) : (
        <div className="space-y-4">
          {items.map((team) => (
            <div key={team.id} className="panel p-5">
              <div className="mb-3 flex flex-col gap-3 md:flex-row md:items-end md:justify-between">
                <form onSubmit={(e) => void rename(team, e)} className="flex flex-1 gap-2">
                  <label className="min-w-0 flex-1">
                    <span className="label">Team name</span>
                    <input
                      key={`${team.id}-${team.name}`}
                      className="field"
                      name="name"
                      defaultValue={team.name}
                      required
                      minLength={2}
                      maxLength={128}
                    />
                  </label>
                  <button className="btn-ghost self-end">Rename</button>
                </form>
                <div className="flex items-center justify-between gap-3 md:justify-end">
                  <span className="text-sm text-slate-mute">{team.memberIds.length} members</span>
                  <button type="button" className="btn-ghost" onClick={() => void removeTeam(team)}>Delete team</button>
                </div>
              </div>
              <div className="mb-4 max-w-md">
                <label className="label" htmlFor={`manager-${team.id}`}>Team manager</label>
                <select
                  id={`manager-${team.id}`}
                  className="field"
                  value={team.managerUserId || ""}
                  onChange={(e) => void setManager(team, e.target.value)}
                >
                  <option value="">No team manager</option>
                  {members.map((member) => (
                    <option key={member.id} value={member.id}>{member.fullName} · {member.email}</option>
                  ))}
                </select>
              </div>
              <p className="mb-2 text-sm font-medium">Team members</p>
              <div className="grid gap-2 md:grid-cols-2">
                {members.map((member) => (
                  <label key={member.id} className="flex items-center gap-2 text-sm">
                    <input
                      type="checkbox"
                      checked={team.memberIds.includes(member.id)}
                      onChange={() => void toggle(team, member.id)}
                    />
                    <span>{member.fullName} · {member.email}</span>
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
