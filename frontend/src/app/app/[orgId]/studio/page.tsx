"use client";

import { FormEvent, useState } from "react";
import { useParams } from "next/navigation";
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

  async function generateImage(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setBusy(true);
    setError("");
    setImageNote("");
    setImageUrl("");
    const fd = new FormData(e.currentTarget);
    try {
      const res = await api<{ ok: boolean; url?: string; error?: string; openaiConfigured?: boolean }>(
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
    <div>
      <PageHeader
        title="AI Creative Studio"
        subtitle="Generate Meta-safe real estate ad copy for Facebook and Instagram placements. Uses OpenAI when configured; otherwise housing-safe templates."
      />
      {error ? <ErrorBanner message={error} /> : null}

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

      {note ? <p className="mt-3 text-xs text-ink-mute">{note}</p> : null}

      <form onSubmit={generateImage} className="panel mt-6 grid gap-3 p-5">
        <h2 className="font-display text-lg font-semibold">AI image generation</h2>
        <p className="text-sm text-ink-mute">
          Calls the configured image provider. Failures are reported honestly — no fake assets.
        </p>
        <label className="label">Prompt</label>
        <textarea
          className="field min-h-[88px]"
          name="prompt"
          required
          placeholder="Photoreal exterior of a modern residential tower at golden hour, no text overlay"
        />
        <button className="btn-ghost w-fit" disabled={busy}>
          {busy ? "Requesting…" : "Generate image"}
        </button>
        {imageNote ? <p className="text-sm text-ink-mute">{imageNote}</p> : null}
        {imageUrl ? (
          // eslint-disable-next-line @next/next/no-img-element
          <img src={imageUrl} alt="Generated creative" className="mt-2 max-h-80 rounded-2xl object-cover" />
        ) : null}
      </form>

      {items.length === 0 ? (
        <div className="mt-6">
          <EmptyState
            title="No creatives yet"
            body="Generate variations, edit copy, then take a selected creative into Campaign Builder."
          />
        </div>
      ) : (
        <div className="mt-6 grid gap-4 lg:grid-cols-[1fr_1fr]">
          <div className="space-y-3">
            {items.map((c) => (
              <button
                key={c.id}
                type="button"
                onClick={() => setSelected(c)}
                className={`panel w-full p-4 text-left transition ${selected?.id === c.id ? "ring-2 ring-signal" : ""}`}
              >
                <p className="text-xs font-semibold uppercase tracking-wide text-ink-mute">
                  {c.source} · {c.callToAction}
                </p>
                <p className="mt-2 font-semibold">{c.headline}</p>
                <p className="mt-1 line-clamp-3 text-sm text-ink-mute">{c.primaryText}</p>
              </button>
            ))}
          </div>
          {selected ? (
            <div className="panel animate-rise p-5">
              <p className="label">Preview · {selected.placement}</p>
              <div className="mt-3 overflow-hidden rounded-2xl border border-ink/10 bg-white">
                <div className="h-40 bg-hero" />
                <div className="p-4">
                  <p className="text-sm whitespace-pre-wrap">{selected.primaryText}</p>
                  <p className="mt-3 font-display text-lg font-bold">{selected.headline}</p>
                  <p className="text-sm text-ink-mute">{selected.description}</p>
                  <button className="btn-primary mt-4" type="button">{selected.callToAction}</button>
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
            </div>
          ) : null}
        </div>
      )}
    </div>
  );
}
