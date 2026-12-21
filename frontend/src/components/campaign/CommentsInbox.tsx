"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import Link from "next/link";
import { Copy, ExternalLink, MessageCircle, RefreshCw, Send } from "lucide-react";
import { api, ApiError } from "@/lib/api";
import { useBrandKit, displayPhone } from "@/lib/brand";
import { INTENT_LABEL, commentIntent, contactLine, suggestReply } from "@/lib/commentReplies";
import { EmptyState, ErrorBanner, LoadingBlock, StatusPill } from "@/components/ui";

export type AdComment = {
  id: string;
  postId: string;
  campaignId: string;
  campaignName: string;
  message: string;
  fromName: string;
  createdTime: string;
  replies: number;
  replied: boolean;
  permalink: string;
};

type ListResponse = { live: boolean; demo?: boolean; items: AdComment[]; warning?: string };

function ago(iso: string): string {
  const t = Date.parse(iso);
  if (!Number.isFinite(t)) return "";
  const m = Math.max(0, Math.round((Date.now() - t) / 60000));
  if (m < 60) return `${m || 1} min ago`;
  const h = Math.round(m / 60);
  if (h < 24) return `${h} h ago`;
  const d = Math.round(h / 24);
  return d === 1 ? "yesterday" : `${d} days ago`;
}

/**
 * Comments on the org's Facebook ads with a suggested reply each. Replies post as the Page when
 * LeadOrbit has permission; otherwise the dealer copies the reply and answers on Facebook.
 */
export function CommentsInbox({
  orgId,
  token,
  campaignId,
  compact = false,
}: {
  orgId: string;
  token: string;
  /** Limit to one campaign (campaign page). */
  campaignId?: string;
  compact?: boolean;
}) {
  const { brand } = useBrandKit(orgId, token);
  const [data, setData] = useState<ListResponse | null>(null);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  const [filter, setFilter] = useState<"open" | "all">("open");
  /** Draft reply per comment id (starts as the suggestion). */
  const [drafts, setDrafts] = useState<Record<string, string>>({});
  const [sending, setSending] = useState("");
  const [sent, setSent] = useState<Record<string, true>>({});
  /** Set once Meta says LeadOrbit can't reply: switch every row to copy + open on Facebook. */
  const [noPermission, setNoPermission] = useState(false);
  const [copied, setCopied] = useState("");

  const load = useCallback(async () => {
    setLoading(true);
    setError("");
    try {
      const q = campaignId ? `?campaignId=${encodeURIComponent(campaignId)}` : "";
      setData(await api<ListResponse>(`/api/v1/orgs/${orgId}/comments${q}`, { token }));
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Couldn't load comments. Try Refresh.");
    } finally {
      setLoading(false);
    }
  }, [orgId, token, campaignId]);

  useEffect(() => {
    void load();
  }, [load]);

  const contact = contactLine(brand?.phone ? displayPhone(brand.phone) : "");
  const items = useMemo(() => data?.items || [], [data]);
  const open = items.filter((c) => !c.replied && !sent[c.id]);
  const shown = filter === "open" ? open : items;

  function draftFor(c: AdComment): string {
    return drafts[c.id] ?? suggestReply(c.message, c.fromName, contact);
  }

  async function copy(c: AdComment) {
    try {
      await navigator.clipboard.writeText(draftFor(c));
      setCopied(c.id);
      window.setTimeout(() => setCopied((x) => (x === c.id ? "" : x)), 2500);
    } catch {
      setError("Couldn't copy. Select the reply text and copy it yourself.");
    }
  }

  async function send(c: AdComment) {
    setSending(c.id);
    setError("");
    try {
      await api(`/api/v1/orgs/${orgId}/comments/reply`, {
        method: "POST",
        token,
        body: { postId: c.postId, commentId: c.id, message: draftFor(c) },
      });
      setSent((s) => ({ ...s, [c.id]: true }));
    } catch (e) {
      if (e instanceof ApiError && e.body?.code === "needs_permission") {
        setNoPermission(true);
        await copy(c);
      } else {
        setError(e instanceof ApiError ? e.message : "The reply wasn't sent. Try again.");
      }
    } finally {
      setSending("");
    }
  }

  if (!data && loading) return <LoadingBlock label="Reading comments from Facebook…" />;

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex gap-1 rounded-lg bg-electric-mist p-1 text-sm">
          {(["open", "all"] as const).map((f) => (
            <button
              key={f}
              type="button"
              className={`rounded-md px-3 py-1 font-semibold ${filter === f ? "bg-white text-ink shadow-sm" : "text-slate-mute"}`}
              onClick={() => setFilter(f)}
            >
              {f === "open" ? `Not answered (${open.length})` : `All (${items.length})`}
            </button>
          ))}
        </div>
        <button type="button" className="btn-ghost" disabled={loading} onClick={() => void load()}>
          <RefreshCw size={15} className={loading ? "animate-spin" : ""} /> Refresh
        </button>
      </div>

      {error ? <ErrorBanner message={error} /> : null}
      {data?.warning ? (
        <div className="rounded-xl border border-amber-300 bg-amber-50 px-4 py-3 text-sm text-amber-950">{data.warning}</div>
      ) : null}
      {data?.demo ? (
        <p className="rounded-xl bg-electric-mist px-4 py-2 text-sm text-slate-mute">
          Demo comments: connect Meta to see real comments from your ads.
        </p>
      ) : null}
      {noPermission ? (
        <div className="rounded-xl border border-amber-300 bg-amber-50 px-4 py-3 text-sm text-amber-950">
          <p className="font-semibold">LeadOrbit can&apos;t post replies on your Page yet</p>
          <p className="mt-1">
            The reply is copied. Press <b>Open on Facebook</b>, paste it under the comment and send. To reply from here,
            your LeadOrbit admin adds the <code>pages_manage_engagement</code> permission to the Meta login, then you
            reconnect Meta in <Link href={`/app/${orgId}/meta`} className="underline">Integrations</Link>.
          </p>
        </div>
      ) : null}

      {!shown.length ? (
        compact ? (
          <p className="text-sm text-slate-mute">
            {items.length ? "All comments are answered. 🎉" : "No comments on this ad yet."}
          </p>
        ) : (
          <EmptyState
            title={items.length ? "All comments answered" : "No comments yet"}
            body={
              items.length
                ? "Every comment on your ads has a reply from your Page. New ones show up here."
                : "When people comment on your Facebook ads (“price?”, “location?”), they show up here with a ready reply. Instagram comments aren't shown yet."
            }
          />
        )
      ) : (
        <ul className="space-y-3">
          {shown.map((c) => {
            const done = c.replied || !!sent[c.id];
            const intent = commentIntent(c.message);
            return (
              <li key={c.id} className="panel space-y-2 p-4">
                <div className="flex flex-wrap items-center gap-2 text-sm">
                  <MessageCircle size={16} className="text-slate-mute" aria-hidden />
                  <span className="font-semibold text-ink">{c.fromName || "Someone"}</span>
                  <span className="text-slate-mute">{ago(c.createdTime)}</span>
                  <StatusPill tone={intent === "other" ? "neutral" : "info"}>{INTENT_LABEL[intent]}</StatusPill>
                  {done ? <StatusPill tone="success">✓ Answered</StatusPill> : null}
                  {!campaignId && c.campaignName ? (
                    <Link
                      href={`/app/${orgId}/campaigns/${encodeURIComponent(c.campaignId)}`}
                      className="ml-auto truncate text-xs text-slate-mute underline"
                    >
                      {c.campaignName}
                    </Link>
                  ) : null}
                </div>
                <p className="whitespace-pre-line text-ink">{c.message || <i className="text-slate-mute">(photo or sticker)</i>}</p>
                {done ? null : (
                  <>
                    <label className="block">
                      <span className="sr-only">Reply to {c.fromName || "this comment"}</span>
                      <textarea
                        className="field min-h-[72px] w-full text-sm"
                        value={draftFor(c)}
                        maxLength={1000}
                        onChange={(e) => setDrafts((d) => ({ ...d, [c.id]: e.target.value }))}
                      />
                    </label>
                    <div className="flex flex-wrap items-center gap-2">
                      {noPermission ? null : (
                        <button
                          type="button"
                          className="btn-signal"
                          disabled={!!sending || !draftFor(c).trim()}
                          onClick={() => void send(c)}
                        >
                          <Send size={15} /> {sending === c.id ? "Sending…" : "Reply as your Page"}
                        </button>
                      )}
                      <button type="button" className="btn-ghost" onClick={() => void copy(c)}>
                        <Copy size={15} /> {copied === c.id ? "Copied ✓" : "Copy reply"}
                      </button>
                      {c.permalink ? (
                        <a className="btn-ghost inline-flex" href={c.permalink} target="_blank" rel="noopener noreferrer">
                          <ExternalLink size={15} /> Open on Facebook
                        </a>
                      ) : null}
                    </div>
                  </>
                )}
              </li>
            );
          })}
        </ul>
      )}
      {!compact ? (
        <p className="text-xs text-slate-mute">
          Tip: answer within an hour. Reply publicly to move people to WhatsApp, and avoid posting prices in public
          comments so competitors don&apos;t copy them.
        </p>
      ) : null}
    </div>
  );
}
