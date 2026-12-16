"use client";

import { useEffect, useState } from "react";
import { api, ApiError } from "@/lib/api";
import { startJobPoller } from "@/lib/jobPoll";
import type { Campaign, Property } from "@/lib/types";
import type { AiJob } from "./types";
import {
  VIDEO_ERROR_KIND_LABELS,
  VIDEO_PHASE_LABELS,
  VIDEO_TYPES,
  isRawVideoResult,
} from "./types";
import { ErrorBanner } from "@/components/ui";

function phaseLabel(job: AiJob): string {
  const phase = job.phase || "";
  if (phase && VIDEO_PHASE_LABELS[phase]) return VIDEO_PHASE_LABELS[phase];
  if (job.status === "queued") return VIDEO_PHASE_LABELS.queued;
  if (job.status === "completed") return VIDEO_PHASE_LABELS.completed;
  if (job.status === "failed") return VIDEO_PHASE_LABELS.failed;
  return job.status;
}

function errorKindLabel(job: AiJob): string | null {
  if (!job.errorKind) return null;
  return VIDEO_ERROR_KIND_LABELS[job.errorKind] || job.errorKind;
}

type Props = {
  orgId: string;
  token: string;
  properties: Property[];
  campaigns: Campaign[];
  geminiConfigured: boolean | null;
  onAssetCreated?: () => void;
};

export function VideosWorkspace({
  orgId,
  token,
  properties,
  campaigns,
  geminiConfigured,
  onAssetCreated,
}: Props) {
  const [propertyId, setPropertyId] = useState("");
  const [campaignId, setCampaignId] = useState("");
  const [videoType, setVideoType] = useState("short_ad");
  const [language, setLanguage] = useState("en");
  const [durationSec, setDurationSec] = useState(8);
  const [aspectRatio, setAspectRatio] = useState("9:16");
  const [script, setScript] = useState("");
  const [referenceImageUrl, setReferenceImageUrl] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [note, setNote] = useState("");
  const [job, setJob] = useState<AiJob | null>(null);
  const [previewUrl, setPreviewUrl] = useState("");

  const property = properties.find((p) => p.id === propertyId);

  useEffect(() => {
    if (!job || !token) return;
    if (job.status === "completed" || job.status === "failed") return;
    const stop = startJobPoller<AiJob>({
      path: `/api/v1/orgs/${orgId}/creative-studio/videos/jobs/${job.id}`,
      token,
      baseMs: 4000,
      maxMs: 45_000,
      onJob: (j) => {
        setJob(j);
        if (j.status === "completed") {
          try {
            const result = JSON.parse(j.resultJson || "{}") as {
              url?: string;
              estimatedCostUsd?: number;
              videoKind?: string;
            };
            if (result.url) setPreviewUrl(result.url);
            const raw = isRawVideoResult(j.resultJson);
            const cost =
              result.estimatedCostUsd != null
                ? ` · est. $${result.estimatedCostUsd.toFixed(3)}`
                : "";
            setNote(
              raw
                ? `Raw Gemini video saved (composition skipped on this host)${cost}`
                : `Composed video ready${cost}`,
            );
            onAssetCreated?.();
          } catch {
            setNote("Video job completed");
          }
        }
        if (j.status === "failed") {
          const kind = errorKindLabel(j);
          setError(
            kind
              ? `${kind}: ${j.errorMessage || "Video generation failed"}`
              : j.errorMessage || "Video generation failed",
          );
        } else if (j.phase === "composing" || j.phase === "uploading" || j.phase === "generating") {
          setNote(`${phaseLabel(j)} · ${j.progress}%`);
        }
      },
      onTransientError: (err) => {
        // Edge 429 / Cloudflare HTML must not mark the Gemini job failed.
        if (err.cloudflareChallenge || err.status === 429) {
          setNote("Waiting on edge rate limit — generation still running; retrying…");
        }
      },
    });
    return stop;
  }, [job, token, orgId, onAssetCreated]);

  async function draftScript() {
    if (!token) return;
    setBusy(true);
    setError("");
    try {
      const res = await api<{
        items: { primaryText?: string; headline?: string }[];
      }>(`/api/v1/orgs/${orgId}/creative-studio/copy`, {
        method: "POST",
        token,
        body: {
          propertyName: property?.name || "Property",
          location: property?.location || "",
          tone: "professional",
          placement: "instagram_reels",
          variations: 3,
          verifiedFacts: [property?.name, property?.location, property?.priceLabel, property?.description]
            .filter(Boolean)
            .join(" · "),
        },
        timeoutMs: 90000,
      });
      const best = res.items?.[0];
      const draft = [
        best?.headline,
        best?.primaryText,
        language === "hi" ? "(Hindi delivery preferred where voice supports it.)" : "",
      ]
        .filter(Boolean)
        .join(". ");
      setScript(draft.slice(0, 800));
      setNote("Script drafted from verified property facts — edit before generating.");
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Script draft failed");
    } finally {
      setBusy(false);
    }
  }

  async function enqueueVideo() {
    if (!token) return;
    if (!script.trim()) {
      setError("Enter or generate a script before creating a video");
      return;
    }
    setBusy(true);
    setError("");
    setNote("");
    setPreviewUrl("");
    try {
      const j = await api<AiJob>(`/api/v1/orgs/${orgId}/creative-studio/videos/jobs`, {
        method: "POST",
        token,
        body: {
          script,
          durationSec,
          aspectRatio,
          propertyId: propertyId || undefined,
          campaignId: campaignId || undefined,
          headline: property?.name || "Property short",
          primaryText: script.slice(0, 200),
          referenceImageUrl:
            videoType === "image_to_video" || referenceImageUrl
              ? referenceImageUrl || undefined
              : undefined,
          videoType,
          language,
          ctaText: "Learn more",
          compose: ["promo", "short_ad", "reels", "walkthrough", "cinematic", "voiceover"].includes(
            videoType,
          ),
          idempotencyKey: `${orgId}-vid-${Date.now()}`,
        },
      });
      setJob(j);
      setNote(
        "Video job queued — Gemini Omni generates the clip; FFmpeg burns captions/CTA when available.",
      );
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Could not queue video job");
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="space-y-4">
      {geminiConfigured === false ? (
        <div className="panel space-y-2 p-4">
          <p className="font-semibold">Video provider not configured</p>
          <p className="text-sm text-ink-mute">
            Set <code className="rounded bg-mist px-1">GEMINI_API_KEY</code> on the server for Gemini
            Omni Flash shorts (4–15s). Jobs refuse to invent completed videos without credentials.
          </p>
        </div>
      ) : null}
      {error ? <ErrorBanner message={error} /> : null}
      {note ? (
        <p className="rounded-xl bg-mist/80 px-4 py-2 text-sm font-semibold text-signal-dim">{note}</p>
      ) : null}

      <div className="grid gap-4 lg:grid-cols-[280px_minmax(0,1fr)]">
        <aside className="panel space-y-3 p-4">
          <p className="label">Video brief</p>
          <div>
            <label className="label" htmlFor="v-prop">
              Property
            </label>
            <select
              id="v-prop"
              className="field"
              value={propertyId}
              onChange={(e) => setPropertyId(e.target.value)}
            >
              <option value="">Select property</option>
              {properties.map((p) => (
                <option key={p.id} value={p.id}>
                  {p.name}
                </option>
              ))}
            </select>
          </div>
          <div>
            <label className="label" htmlFor="v-camp">
              Campaign
            </label>
            <select
              id="v-camp"
              className="field"
              value={campaignId}
              onChange={(e) => setCampaignId(e.target.value)}
            >
              <option value="">Optional</option>
              {campaigns.map((c) => (
                <option key={c.id} value={c.id}>
                  {c.name || c.id}
                </option>
              ))}
            </select>
          </div>
          <div>
            <label className="label" htmlFor="v-type">
              Video type
            </label>
            <select
              id="v-type"
              className="field"
              value={videoType}
              onChange={(e) => setVideoType(e.target.value)}
            >
              {VIDEO_TYPES.map((t) => (
                <option key={t.id} value={t.id}>
                  {t.label}
                </option>
              ))}
            </select>
          </div>
          <div className="grid grid-cols-2 gap-2">
            <div>
              <label className="label" htmlFor="v-lang">
                Language
              </label>
              <select
                id="v-lang"
                className="field"
                value={language}
                onChange={(e) => setLanguage(e.target.value)}
              >
                <option value="en">English</option>
                <option value="hi">Hindi</option>
              </select>
            </div>
            <div>
              <label className="label" htmlFor="v-dur">
                Duration
              </label>
              <select
                id="v-dur"
                className="field"
                value={durationSec}
                onChange={(e) => setDurationSec(Number(e.target.value))}
              >
                <option value={4}>4s</option>
                <option value={8}>8s</option>
                <option value={10}>10s</option>
                <option value={15}>15s</option>
              </select>
            </div>
          </div>
          <div>
            <label className="label" htmlFor="v-aspect">
              Aspect ratio
            </label>
            <select
              id="v-aspect"
              className="field"
              value={aspectRatio}
              onChange={(e) => setAspectRatio(e.target.value)}
            >
              <option value="9:16">9:16 Reels / Stories</option>
              <option value="16:9">16:9 Landscape</option>
            </select>
          </div>
          <div>
            <label className="label" htmlFor="v-ref">
              Reference image URL (image-to-video)
            </label>
            <input
              id="v-ref"
              className="field text-xs"
              placeholder="https://… property photo (optional)"
              value={referenceImageUrl}
              onChange={(e) => setReferenceImageUrl(e.target.value)}
            />
          </div>
          <button
            type="button"
            className="btn-ghost w-full"
            disabled={busy}
            onClick={() => void draftScript()}
          >
            Generate script
          </button>
          <button
            type="button"
            className="btn-signal w-full"
            disabled={busy || geminiConfigured === false}
            onClick={() => void enqueueVideo()}
          >
            {busy ? "Working…" : "Generate video"}
          </button>
        </aside>

        <section className="space-y-4">
          <div className="panel space-y-2 p-4">
            <p className="label">Script (editable)</p>
            <textarea
              className="field min-h-[160px]"
              value={script}
              onChange={(e) => setScript(e.target.value)}
              placeholder="Property promo script based on verified facts only…"
            />
          </div>
          <div className="panel p-4">
            <p className="label">Preview & status</p>
            {job ? (
              <div className="mt-2 rounded-lg bg-mist/80 p-3 text-sm">
                <p className="font-semibold">
                  {phaseLabel(job)} · {job.progress}%
                  {job.provider ? ` · ${job.provider}` : ""}
                </p>
                <p className="mt-0.5 text-xs text-ink-mute">
                  Status: {job.status}
                  {job.phase ? ` · stage ${job.phase}` : ""}
                </p>
                {job.errorMessage ? (
                  <p className="mt-1 text-danger">
                    {errorKindLabel(job) ? `${errorKindLabel(job)} — ` : ""}
                    {job.errorMessage}
                  </p>
                ) : null}
              </div>
            ) : (
              <p className="mt-2 text-sm text-ink-mute">
                Queue a job to see live progress. Incomplete jobs never show a fake finished video.
              </p>
            )}
            {previewUrl ? (
              <video
                className="mt-4 max-h-[480px] w-full rounded-xl border border-ink/10 bg-black"
                src={previewUrl}
                controls
                playsInline
              />
            ) : null}
          </div>
        </section>
      </div>
    </div>
  );
}
