"use client";

import { FormEvent, useEffect, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { Check, Copy } from "lucide-react";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { EmptyState, ErrorBanner, LoadingBlock, PageHeader } from "@/components/ui";

type Member = {
  id: string;
  email: string;
  fullName: string;
  role?: string;
  roleName?: string;
  status?: string;
};
type Invitation = {
  id: string;
  email: string;
  role: string;
  status: "pending" | "accepted" | "revoked" | "expired" | string;
  expiresAt: string;
  createdAt: string;
};
type ShareLink = { email: string; acceptUrl: string };

export default function TeamPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [items, setItems] = useState<Member[] | null>(null);
  const [invitations, setInvitations] = useState<Invitation[] | null>(null);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [shareLinks, setShareLinks] = useState<ShareLink[]>([]);
  const [copiedUrl, setCopiedUrl] = useState("");
  const [busy, setBusy] = useState(false);
  const [actionId, setActionId] = useState("");

  async function load() {
    if (!token) return;
    const [members, invites] = await Promise.all([
      api<{ items: Member[] }>(`/api/v1/orgs/${orgId}/rbac/members`, { token }).catch(() =>
        api<{ items: Member[] }>(`/api/v1/orgs/${orgId}/members`, { token }),
      ),
      api<{ items: Invitation[] }>(`/api/v1/orgs/${orgId}/invitations`, { token }),
    ]);
    setItems(members.items);
    setInvitations(invites.items);
  }

  useEffect(() => {
    load().catch((e) => setError(e instanceof ApiError ? e.message : "Failed to load organization members"));
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [orgId, token]);

  async function copyLink(url: string) {
    try {
      await navigator.clipboard.writeText(url);
      setCopiedUrl(url);
      window.setTimeout(() => setCopiedUrl((cur) => (cur === url ? "" : cur)), 2000);
    } catch {
      setError("Could not copy link automatically. Please copy it manually.");
    }
  }

  async function invite(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    setNotice("");
    setShareLinks([]);
    const form = e.currentTarget;
    const fd = new FormData(form);
    try {
      const emails = String(fd.get("emails") || "")
        .split(/[\s,;]+/)
        .map((value) => value.trim().toLowerCase())
        .filter(Boolean);
      if (emails.length === 0) throw new ApiError(400, "Bad Request", "Enter at least one email address.");
      const result = await api<{
        invitedCount: number;
        items: { email: string; status: string; delivered?: boolean; acceptUrl?: string; reason?: string }[];
      }>(`/api/v1/orgs/${orgId}/invitations/bulk`, {
        method: "POST",
        token,
        body: { emails, role: String(fd.get("role")) },
      });
      form.reset();
      const undelivered = result.items.filter(
        (item): item is { email: string; status: string; acceptUrl: string } =>
          item.status === "pending" && !item.delivered && Boolean(item.acceptUrl),
      );
      const skipped = result.items.filter((item) => item.status !== "pending");
      const details = [
        `Invitations created: ${result.invitedCount} of ${emails.length}.`,
        ...skipped.map((item) => `${item.email}: ${item.reason || item.status}`),
      ];
      setNotice(details.join(" "));
      setShareLinks(undelivered.map((u) => ({ email: u.email, acceptUrl: u.acceptUrl })));
      await load();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Invitation failed");
    } finally {
      setBusy(false);
    }
  }

  async function resend(invitationId: string, email: string) {
    setActionId(invitationId);
    setError("");
    setNotice("");
    setShareLinks([]);
    try {
      const result = await api<{ delivered?: boolean; acceptUrl?: string }>(
        `/api/v1/orgs/${orgId}/invitations/${invitationId}/resend`,
        { method: "POST", token, body: {} },
      );
      if (result.delivered) {
        setNotice("Invitation resent.");
      } else if (result.acceptUrl) {
        setNotice("Invitation renewed. Email delivery is not configured — share the secure link below.");
        setShareLinks([{ email, acceptUrl: result.acceptUrl }]);
      } else {
        setNotice("Invitation renewed.");
      }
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
    <div className="min-w-0 max-w-full">
      <PageHeader
        title="Members and teams"
        subtitle="Invite people to your organization, assign their role, and organize members into teams."
      />
      {error ? <ErrorBanner message={error} /> : null}
      {notice ? (
        <div
          role="status"
          className="mb-4 rounded-lg border border-electric/20 bg-electric-soft px-4 py-3 text-sm text-ink"
        >
          <p>{notice}</p>
          {shareLinks.length > 0 ? (
            <ul className="mt-2.5 space-y-2">
              {shareLinks.map((link) => (
                <li
                  key={link.email}
                  className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-slate-line bg-white px-3 py-2 text-xs"
                >
                  <div className="min-w-0 flex-1">
                    <p className="font-semibold text-graphite">{link.email}</p>
                    <p className="break-all font-mono text-[11px] text-slate-mute">{link.acceptUrl}</p>
                  </div>
                  <button
                    type="button"
                    className="btn-ghost h-8 shrink-0 px-2.5 text-xs"
                    onClick={() => void copyLink(link.acceptUrl)}
                  >
                    {copiedUrl === link.acceptUrl ? (
                      <>
                        <Check className="size-3.5 text-success" aria-hidden />
                        Copied
                      </>
                    ) : (
                      <>
                        <Copy className="size-3.5" aria-hidden />
                        Copy link
                      </>
                    )}
                  </button>
                </li>
              ))}
            </ul>
          ) : null}
        </div>
      ) : null}

      <form
        onSubmit={invite}
        className="panel mb-6 grid min-w-0 grid-cols-1 gap-4 p-5 lg:grid-cols-[minmax(0,1fr)_210px_auto]"
      >
        <div className="min-w-0">
          <label className="label" htmlFor="invite-emails">
            Email addresses
          </label>
          <textarea
            id="invite-emails"
            className="field min-h-24"
            name="emails"
            required
            placeholder="person1@company.com, person2@company.com"
          />
        </div>
        <div className="min-w-0">
          <label className="label" htmlFor="invite-role">
            Organization role
          </label>
          <select id="invite-role" className="field" name="role" defaultValue="sales_executive">
            <option value="sales_executive">Sales Executive / Member</option>
            <option value="marketing_manager">Marketing Manager</option>
            <option value="sales_manager">Sales Manager</option>
            <option value="crm_manager">CRM / Lead Manager</option>
            <option value="analyst">Analyst / Viewer</option>
            <option value="organization_admin">Admin</option>
          </select>
        </div>
        <div className="flex min-w-0 items-end">
          <button className="btn-primary w-full whitespace-nowrap lg:w-auto" disabled={busy}>
            {busy ? "Sending…" : "Send invitation"}
          </button>
        </div>
        <p className="text-xs text-ink-mute lg:col-span-3">
          Enter one or more emails separated by commas, spaces or new lines. Existing LeadOrbit users accept with their current account; new users create an account with the invited email.
        </p>
        <div className="lg:col-span-3">
          <Link className="btn-ghost" href={`/app/${orgId}/settings/teams`}>
            Manage teams and team members
          </Link>
        </div>
      </form>

      <section className="mb-6 min-w-0">
        <h2 className="mb-3 text-lg font-semibold">Organization members</h2>
        {items === null ? (
          <LoadingBlock />
        ) : items.length === 0 ? (
          <EmptyState title="No members" body="The organization owner should appear after registration." />
        ) : (
          <div className="panel overflow-hidden">
            <ul className="divide-y divide-ink/10">
              {items.map((m) => (
                <li
                  key={m.id}
                  className="flex flex-wrap items-center justify-between gap-3 px-5 py-4"
                >
                  <div className="min-w-0 flex-1">
                    <p className="truncate font-medium text-ink">{m.fullName}</p>
                    <p className="truncate text-sm text-ink-mute">{m.email}</p>
                  </div>
                  <span className="shrink-0 whitespace-nowrap rounded-full border border-slate-line bg-mist px-3 py-1 text-xs font-semibold uppercase tracking-wide text-ink">
                    {m.roleName || m.role || "Member"}
                  </span>
                </li>
              ))}
            </ul>
          </div>
        )}
      </section>

      <section className="min-w-0">
        <h2 className="mb-3 text-lg font-semibold">Invitations</h2>
        {invitations === null ? (
          <LoadingBlock />
        ) : invitations.length === 0 ? (
          <EmptyState title="No invitations yet" body="Invitations you send will appear here." />
        ) : (
          <div className="panel overflow-hidden">
            <ul className="divide-y divide-ink/10">
              {invitations.map((item) => (
                <li
                  key={item.id}
                  className="flex flex-col gap-3 px-5 py-4 md:flex-row md:items-center md:justify-between"
                >
                  <div className="min-w-0 flex-1">
                    <p className="truncate font-medium">{item.email}</p>
                    <p className="text-xs text-ink-mute">
                      {item.role.replaceAll("_", " ")} · {item.status} · expires{" "}
                      {new Date(item.expiresAt).toLocaleDateString()}
                    </p>
                  </div>
                  {item.status === "pending" || item.status === "expired" ? (
                    <div className="flex shrink-0 flex-wrap gap-2">
                      <button
                        type="button"
                        className="btn-ghost"
                        disabled={Boolean(actionId)}
                        onClick={() => void resend(item.id, item.email)}
                      >
                        {actionId === item.id ? "Working…" : "Resend"}
                      </button>
                      {item.status === "pending" ? (
                        <button
                          type="button"
                          className="btn-ghost"
                          disabled={Boolean(actionId)}
                          onClick={() => void revoke(item.id)}
                        >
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
