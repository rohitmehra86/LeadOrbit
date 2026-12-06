"use client";

import { FormEvent, useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { MessageSquareText, Sparkles, Wand2 } from "lucide-react";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Creative } from "@/lib/types";
import { ErrorBanner, EmptyState, PageHeader } from "@/components/ui";

export default function StudioPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const { token } = useAuth();
  const [items, setItems] = useState<Creative[]>([]);
  const [note, setNote] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [selected, setSelected] = useState<Creative | null>(null);
  const [imageNote, setImageNote] = useState("");
  const [imageUrl, setImageUrl] = useState("");
  const [tab, setTab] = useState<"copy" | "image">("copy");

  async function generateImage(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    setImageNote("");
    setImageUrl("");
    const fd = new FormData(e.currentTarget);
    try {
      const res = await api<{ ok: boolean; url?: string; error?: string }>(
        `/api/v1/orgs/${orgId}/ai/images/generate`,
        {
          method: "POST",
          token,
          body: { prompt: String(fd.get("prompt")), size: "1024x1024" },
        },
      );
      if (!res.ok) {
        setImageNote(res.error || "Image generation unavailable");
      } else {
        setImageUrl(res.url || "");
        setImageNote("Provider returned a real image URL");
      }
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Image generation failed");
    } finally {
      setBusy(false);
    }
  }

  async function generate(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    const fd = new FormData(e.currentTarget);
    try {
      const res = await api<{ items: Creative[]; note: string }>(
        `/api/v1/orgs/${orgId}/creatives/generate`,
        {
          method: "POST",
          token,
          body: {
            propertyName: String(fd.get("propertyName")),
            location: String(fd.get("location")),
            tone: String(fd.get("tone")),
            placement: String(fd.get("placement")),
            variations: Number(fd.get("variations") || 3),
          },
        },
      );
      setItems(res.items);
      setNote(res.note);
      setSelected(res.items[0] || null);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Generation failed");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="animate-rise">
      <PageHeader
        title="AI Studio"
        subtitle="Campaign briefs, Meta-safe creatives, images and follow-up drafts — powered by your org data."
      />

      <div className="mb-5 grid gap-3 md:grid-cols-3">
        <ToolCard
          href={`/app/${orgId}/wizard`}
          icon={<Wand2 size={16} />}
          title="Campaign generation"
          body="Interview → ad pack → PAUSED Meta launch."
        />
        <ToolCard
          href={`/app/${orgId}/copilot`}
          icon={<Sparkles size={16} />}
          title="Campaign recommendations"
          body="Strategy, audience and creative concepts."
        />
        <ToolCard
          href={`/app/${orgId}/sales-copilot`}
          icon={<MessageSquareText size={16} />}
          title="WhatsApp follow-ups"
          body="Sales replies and nurturing scripts."
        />
      </div>

      {error ? <ErrorBanner message={error} /> : null}

      <div className="mb-4 flex gap-2 border-b border-slate-line">
        {(
          [
            ["copy", "Ad copy"],
            ["image", "Creative image"],
          ] as const
        ).map(([id, label]) => (
          <button
            key={id}
            type="button"
            onClick={() => setTab(id)}
            className={`border-b-2 px-3 py-2 text-sm font-semibold transition ${
              tab === id
                ? "border-electric text-electric"
                : "border-transparent text-slate-mute hover:text-ink"
            }`}
          >
            {label}
          </button>
        ))}
      </div>

      {tab === "copy" ? (
        <>
          <form onSubmit={generate} className="panel grid gap-3 p-5 md:grid-cols-2">
            <div>
              <label className="label">Property / project</label>
              <input className="field" name="propertyName" required defaultValue="Flat by VRS" />
            </div>
            <div>
              <label className="label">Location</label>
              <input className="field" name="location" required defaultValue="Rajpura" />
            </div>
            <div>
              <label className="label">Tone</label>
              <select className="field" name="tone" defaultValue="professional">
                <option value="professional">Professional</option>
                <option value="urgent">Urgent</option>
                <option value="lifestyle">Lifestyle</option>
              </select>
            </div>
            <div>
              <label className="label">Placement</label>
              <select className="field" name="placement" defaultValue="facebook_feed">
                <option value="facebook_feed">Facebook Feed</option>
                <option value="instagram_feed">Instagram Feed</option>
                <option value="instagram_stories">Instagram Stories</option>
              </select>
            </div>
            <div>
              <label className="label">Variations</label>
              <input className="field" name="variations" type="number" min={1} max={5} defaultValue={3} />
            </div>
            <div className="flex items-end">
              <button className="btn-signal" disabled={busy}>
                {busy ? "Generating…" : "Generate creatives"}
              </button>
            </div>
          </form>
          {note ? <p className="mt-3 text-xs text-slate-mute">{note}</p> : null}

          {items.length === 0 ? (
            <div className="mt-5">
              <EmptyState
                title="No creatives yet"
                body="Generate variations, edit copy, then take them into Campaign Wizard or Campaign Builder."
              />
            </div>
          ) : (
            <div className="mt-5 grid gap-4 lg:grid-cols-2">
              <div className="space-y-3">
                {items.map((c) => (
                  <button
                    key={c.id}
                    type="button"
                    onClick={() => setSelected(c)}
                    className={`panel w-full p-4 text-left transition ${
                      selected?.id === c.id ? "ring-2 ring-electric" : "hover:border-electric/40"
                    }`}
                  >
                    <p className="text-xs font-semibold uppercase tracking-wide text-slate-mute">
                      {c.source} · {c.callToAction}
                    </p>
                    <p className="mt-2 font-semibold">{c.headline}</p>
                    <p className="mt-1 line-clamp-3 text-sm text-slate-mute">{c.primaryText}</p>
                  </button>
                ))}
              </div>
              {selected ? (
                <div className="panel p-5">
                  <p className="label">Live preview · {selected.placement}</p>
                  <div className="mt-3 overflow-hidden rounded-lg border border-slate-line bg-white">
                    <div className="h-36 bg-hero" />
                    <div className="p-4">
                      <p className="whitespace-pre-wrap text-sm">{selected.primaryText}</p>
                      <p className="mt-3 text-lg font-semibold">{selected.headline}</p>
                      <p className="text-sm text-slate-mute">{selected.description}</p>
                      <span className="btn-signal mt-4 inline-flex">{selected.callToAction}</span>
                    </div>
                  </div>
                  <label className="label mt-4">Edit primary text</label>
                  <textarea
                    className="field min-h-28"
                    value={selected.primaryText}
                    onChange={(e) => setSelected({ ...selected, primaryText: e.target.value })}
                  />
                  <label className="label mt-3">Headline</label>
                  <input
                    className="field"
                    value={selected.headline}
                    onChange={(e) => setSelected({ ...selected, headline: e.target.value })}
                  />
                  <Link className="btn-ghost mt-4 inline-flex" href={`/app/${orgId}/wizard`}>
                    Use in Campaign Wizard
                  </Link>
                </div>
              ) : null}
            </div>
          )}
        </>
      ) : (
        <form onSubmit={generateImage} className="panel grid gap-3 p-5">
          <p className="text-sm text-slate-mute">
            Requires <code className="text-xs">OPENAI_API_KEY</code> on the server. Failures are
            reported honestly — no fake assets. Ad copy templates still work without OpenAI.
          </p>
          <label className="label">Prompt</label>
          <textarea
            className="field min-h-[88px]"
            name="prompt"
            required
            placeholder="Photoreal exterior of a modern residential tower at golden hour, no text overlay"
          />
          <button className="btn-signal w-fit" disabled={busy}>
            {busy ? "Requesting…" : "Generate image"}
          </button>
          {imageNote ? (
            <p className="rounded-lg border border-amber-200 bg-amber-50 px-3 py-2 text-sm text-amber-900">
              {imageNote}
            </p>
          ) : null}
          {imageUrl ? (
            // eslint-disable-next-line @next/next/no-img-element
            <img src={imageUrl} alt="Generated creative" className="mt-2 max-h-80 rounded-lg object-cover" />
          ) : null}
        </form>
      )}
    </div>
  );
}

function ToolCard({
  href,
  icon,
  title,
  body,
}: {
  href: string;
  icon: React.ReactNode;
  title: string;
  body: string;
}) {
  return (
    <Link
      href={href}
      className="panel flex gap-3 p-4 transition hover:border-electric/40 hover:shadow-panel"
    >
      <span className="inline-flex h-9 w-9 shrink-0 items-center justify-center rounded-lg bg-electric-soft text-electric">
        {icon}
      </span>
      <div>
        <p className="font-semibold text-ink">{title}</p>
        <p className="mt-0.5 text-sm text-slate-mute">{body}</p>
      </div>
    </Link>
  );
}
