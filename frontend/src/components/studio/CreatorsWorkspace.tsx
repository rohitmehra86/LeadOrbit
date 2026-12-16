"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import { api, ApiError } from "@/lib/api";
import { startJobPoller } from "@/lib/jobPoll";
import type { Property } from "@/lib/types";
import type { AiJob, Creator } from "./types";
import { fileToBase64 } from "./types";
import { ErrorBanner } from "@/components/ui";

type Props = {
  orgId: string;
  token: string;
  properties: Property[];
  heygenConfigured: boolean | null;
};

function creatorNeedsProvision(c: Creator): boolean {
  if (c.status === "revoked" || c.status === "ready") return false;
  return c.status === "pending_provider" || c.status === "failed" || !c.providerAvatarId;
}

function formatAvatarJobError(message: string): string {
  if (/insufficient.?credit|HTTP 402/i.test(message)) {
    return "HeyGen has no API credits left. Top up API credits in the HeyGen dashboard, then click Provision avatar again.";
  }
  if (/authentication failed|HTTP 401|HTTP 403/i.test(message)) {
    return "HeyGen rejected the API key. Check HEYGEN_API_KEY on Render, then Provision avatar again.";
  }
  if (/voice_id is required|no default voice|voiceId is required/i.test(message)) {
    return "This photo avatar needs a Voice ID. Pick a HeyGen voice below, save it on the creator, then generate again.";
  }
  if (/still processing|still rendering|awaiting_provider|retry later with videoId/i.test(message)) {
    return "HeyGen is still rendering — wait for this job to finish, or generate again in a few minutes (same video will resume).";
  }
  return message;
}

type VoiceOption = { id: string; name: string; language?: string; gender?: string };

export function CreatorsWorkspace({ orgId, token, properties, heygenConfigured }: Props) {
  const [items, setItems] = useState<Creator[]>([]);
  const [voices, setVoices] = useState<VoiceOption[]>([]);
  const [displayName, setDisplayName] = useState("");
  const [description, setDescription] = useState("");
  const [language, setLanguage] = useState("en");
  const [voiceId, setVoiceId] = useState("");
  const [consent, setConsent] = useState(false);
  const [photoUrl, setPhotoUrl] = useState("");
  const [fileChosen, setFileChosen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [note, setNote] = useState("");
  const [selectedId, setSelectedId] = useState("");
  const [propertyId, setPropertyId] = useState("");
  const [script, setScript] = useState("");
  const [job, setJob] = useState<AiJob | null>(null);
  const [previewUrl, setPreviewUrl] = useState("");

  const reload = useCallback(async () => {
    const res = await api<{ items: Creator[]; heygenConfigured?: boolean }>(
      `/api/v1/orgs/${orgId}/creative-studio/creators`,
      { token },
    );
    setItems(res.items || []);
  }, [orgId, token]);

  const loadVoices = useCallback(async () => {
    if (heygenConfigured === false) {
      setVoices([]);
      return;
    }
    try {
      const res = await api<{ items: VoiceOption[] }>(
        `/api/v1/orgs/${orgId}/creative-studio/creators/voices?type=public`,
        { token },
      );
      setVoices(res.items || []);
    } catch {
      setVoices([]);
    }
  }, [orgId, token, heygenConfigured]);

  useEffect(() => {
    void reload().catch(() => setItems([]));
  }, [reload]);

  useEffect(() => {
    void loadVoices();
  }, [loadVoices]);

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
            const result = JSON.parse(j.resultJson || "{}") as { url?: string; status?: string };
            if (result.url) setPreviewUrl(result.url);
            if (j.jobType === "avatar_create") {
              setNote(
                result.status === "ready"
                  ? "Avatar ready — you can generate presenter videos"
                  : "Avatar job completed",
              );
            } else {
              setNote("Job completed");
            }
          } catch {
            setNote("Job completed");
          }
          void reload();
        }
        if (j.status === "failed") {
          setError(formatAvatarJobError(j.errorMessage || "Job failed"));
          void reload();
        }
      },
      onTransientError: (err) => {
        if (err.cloudflareChallenge || err.status === 429) {
          setNote("Waiting on edge rate limit — job still running; retrying…");
        } else if (err.status === 502 || err.status === 503 || err.status === 500) {
          setNote(
            "Render/API briefly unavailable (502/500) — HeyGen job is still running; polling will resume…",
          );
        }
      },
    });
    return stop;
  }, [job, token, orgId, reload]);

  async function uploadReference(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const fd = new FormData(e.currentTarget);
    const file = fd.get("file");
    if (!(file instanceof File) || !file.size) {
      setError("Choose a consenting creator photo or short video still");
      return;
    }
    setBusy(true);
    setError("");
    try {
      const dataBase64 = await fileToBase64(file);
      const data = await api<{ url?: string }>(`/api/v1/orgs/${orgId}/media/upload`, {
        method: "POST",
        token,
        body: {
          filename: file.name,
          contentType: file.type || "image/jpeg",
          folder: "ai-creators",
          dataBase64,
        },
        timeoutMs: 60000,
      });
      if (!data.url) throw new Error("Upload returned no URL");
      setPhotoUrl(data.url);
      setFileChosen(false);
      setNote("Reference media uploaded — create a creator or Provision an existing pending one");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Upload failed");
    } finally {
      setBusy(false);
    }
  }

  async function registerCreator() {
    if (!displayName.trim()) {
      setError("Creator name is required");
      return;
    }
    if (!consent) {
      setError("Explicit likeness consent is required");
      return;
    }
    if (heygenConfigured && !photoUrl) {
      setError(
        fileChosen
          ? "Click Upload reference first — choosing a file alone does not upload it"
          : "Upload a reference photo before creating (required when HeyGen is configured)",
      );
      return;
    }
    if (heygenConfigured && !voiceId.trim()) {
      setError("Pick a HeyGen voice — photo avatars have no default voice");
      return;
    }
    setBusy(true);
    setError("");
    try {
      const res = await api<{ creator: Creator; job?: AiJob; note?: string }>(
        `/api/v1/orgs/${orgId}/creative-studio/creators`,
        {
          method: "POST",
          token,
          body: {
            displayName,
            description,
            language,
            voiceId: voiceId || undefined,
            profilePhotoUrl: photoUrl || undefined,
            referenceMediaUrl: photoUrl || undefined,
            consentAccepted: true,
            consentText:
              "I confirm I own or have written permission to create and use this likeness as an AI avatar for marketing.",
          },
        },
      );
      if (res.job) setJob(res.job);
      setNote(res.note || `Creator ${res.creator.displayName} saved (${res.creator.status})`);
      setSelectedId(res.creator.id);
      setDisplayName("");
      setDescription("");
      setConsent(false);
      setPhotoUrl("");
      await reload();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not register creator");
    } finally {
      setBusy(false);
    }
  }

  async function provisionSelected() {
    if (!selectedId) {
      setError("Select a pending creator in the list first");
      return;
    }
    const selected = items.find((c) => c.id === selectedId);
    if (!selected) {
      setError("Selected creator not found");
      return;
    }
    if (!creatorNeedsProvision(selected) && selected.status === "ready") {
      setNote("Avatar already ready");
      return;
    }
    if (!photoUrl && !selected.referenceMediaUrl && !selected.profilePhotoUrl) {
      setError(
        fileChosen
          ? "Click Upload reference first, then Provision avatar"
          : "Upload a reference photo, then click Provision avatar",
      );
      return;
    }
    setBusy(true);
    setError("");
    try {
      const res = await api<{ creator: Creator; job?: AiJob; note?: string }>(
        `/api/v1/orgs/${orgId}/creative-studio/creators/${selectedId}/provision`,
        {
          method: "POST",
          token,
          body: photoUrl
            ? { referenceMediaUrl: photoUrl, profilePhotoUrl: photoUrl }
            : {},
        },
      );
      if (res.job) setJob(res.job);
      setNote(res.note || "Avatar provisioning queued");
      setPhotoUrl("");
      await reload();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not provision avatar");
    } finally {
      setBusy(false);
    }
  }

  async function revoke(id: string) {
    setBusy(true);
    try {
      await api(`/api/v1/orgs/${orgId}/creative-studio/creators/${id}/revoke`, {
        method: "POST",
        token,
        body: {},
      });
      setNote(
        "Creator consent revoked. To use this likeness again: Upload reference → check consent → Create AI Creator (a new record).",
      );
      if (selectedId === id) setSelectedId("");
      await reload();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Revoke failed");
    } finally {
      setBusy(false);
    }
  }

  async function saveVoiceOnSelected() {
    if (!selectedId) {
      setError("Select a creator first");
      return;
    }
    if (!voiceId.trim()) {
      setError("Pick a HeyGen voice first");
      return;
    }
    setBusy(true);
    setError("");
    try {
      const res = await api<{ creator: Creator; note?: string }>(
        `/api/v1/orgs/${orgId}/creative-studio/creators/${selectedId}/voice`,
        { method: "POST", token, body: { voiceId: voiceId.trim() } },
      );
      setNote(res.note || "Voice saved");
      await reload();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Could not save voice");
    } finally {
      setBusy(false);
    }
  }

  async function generatePresenterVideo() {
    if (!selectedId) {
      setError("Select a ready creator");
      return;
    }
    const selected = items.find((c) => c.id === selectedId);
    if (selected && creatorNeedsProvision(selected)) {
      setError(
        `Creator avatar is not ready (status=${selected.status}). Upload a reference photo and click Provision avatar first.`,
      );
      return;
    }
    const effectiveVoice = voiceId.trim() || selected?.voiceId || "";
    if (!effectiveVoice) {
      setError(
        "Pick a HeyGen voice — photo avatars have no default voice. Save it on the creator, then generate.",
      );
      return;
    }
    if (!script.trim()) {
      setError("Script is required");
      return;
    }
    setBusy(true);
    setError("");
    setPreviewUrl("");
    try {
      const j = await api<AiJob>(
        `/api/v1/orgs/${orgId}/creative-studio/creators/${selectedId}/videos/jobs`,
        {
          method: "POST",
          token,
          body: {
            script,
            voiceId: effectiveVoice,
            propertyId: propertyId || undefined,
            aspectRatio: "9:16",
            idempotencyKey: `${orgId}-av-${Date.now()}`,
          },
        },
      );
      setJob(j);
      setNote("Avatar video queued via HeyGen");
      await reload();
    } catch (err) {
      setError(
        formatAvatarJobError(
          err instanceof ApiError ? err.message : "Avatar video failed to queue",
        ),
      );
    } finally {
      setBusy(false);
    }
  }

  const property = properties.find((p) => p.id === propertyId);
  const selected = items.find((c) => c.id === selectedId);
  const canProvision = !!selected && creatorNeedsProvision(selected);
  const activeCreators = items.filter((c) => c.status !== "revoked");
  const revokedCreators = items.filter((c) => c.status === "revoked");
  const recreateSteps =
    heygenConfigured !== false &&
    (fileChosen || !!displayName.trim() || revokedCreators.length > 0) &&
    !photoUrl;

  return (
    <div className="space-y-4">
      {heygenConfigured === false ? (
        <div className="panel space-y-2 p-4">
          <p className="font-semibold">HeyGen not configured</p>
          <p className="text-sm text-ink-mute">
            Creators can be registered with consent records locally. Set{" "}
            <code className="rounded bg-mist px-1">HEYGEN_API_KEY</code> on the server to provision
            avatars and generate presenter videos.
          </p>
        </div>
      ) : null}
      {error ? <ErrorBanner message={error} /> : null}
      {note ? (
        <p className="rounded-xl bg-mist/80 px-4 py-2 text-sm font-semibold text-signal-dim">{note}</p>
      ) : null}
      {recreateSteps ? (
        <div className="rounded-xl border border-signal/30 bg-signal/5 px-4 py-3 text-sm text-ink">
          <p className="font-semibold text-signal-dim">Finish these steps to create an AI Creator</p>
          <ol className="mt-2 list-decimal space-y-1 pl-5 text-ink-mute">
            <li>
              Click <span className="font-semibold text-ink">Upload reference</span>
              {fileChosen ? " (file is selected but not uploaded yet)" : ""}
            </li>
            <li>Tick the likeness consent checkbox</li>
            <li>
              Click <span className="font-semibold text-ink">Create AI Creator</span>
            </li>
          </ol>
          {revokedCreators.length > 0 ? (
            <p className="mt-2 text-xs text-ink-mute">
              Revoked creators cannot be re-used. Create a new record with fresh consent (same name is
              fine).
            </p>
          ) : null}
        </div>
      ) : null}

      <div className="grid gap-4 lg:grid-cols-2">
        <section className="panel space-y-3 p-4">
          <h3 className="font-display text-base font-semibold">Register authorised creator</h3>
          <p className="text-xs text-ink-mute">
            Only upload likenesses you own or have written permission to use. Third-party faces without
            consent are not allowed.
          </p>
          <input
            className="field"
            placeholder="Creator name"
            value={displayName}
            onChange={(e) => setDisplayName(e.target.value)}
          />
          <textarea
            className="field min-h-[70px]"
            placeholder="Short description / role"
            value={description}
            onChange={(e) => setDescription(e.target.value)}
          />
          <div className="grid grid-cols-2 gap-2">
            <select className="field" value={language} onChange={(e) => setLanguage(e.target.value)}>
              <option value="en">English</option>
              <option value="hi">Hindi</option>
            </select>
            <select
              className="field"
              value={voices.some((v) => v.id === voiceId) ? voiceId : ""}
              onChange={(e) => setVoiceId(e.target.value)}
              required={heygenConfigured === true && !voiceId.trim()}
            >
              <option value="">Voice (required for videos)</option>
              {voices.map((v) => (
                <option key={v.id} value={v.id}>
                  {v.name}
                  {v.language ? ` · ${v.language}` : ""}
                  {v.gender ? ` · ${v.gender}` : ""}
                </option>
              ))}
            </select>
          </div>
          {heygenConfigured ? (
            <div className="space-y-1">
              <input
                className="field font-mono text-xs"
                placeholder="Or paste HeyGen voice ID"
                value={voiceId}
                onChange={(e) => setVoiceId(e.target.value.trim())}
                aria-label="HeyGen voice ID"
              />
              {!voices.length ? (
                <p className="text-xs text-ink-mute">
                  Voice list did not load — paste an ID from the{" "}
                  <a
                    className="font-semibold text-signal underline"
                    href="https://app.heygen.com/voices"
                    target="_blank"
                    rel="noreferrer"
                  >
                    HeyGen voice library
                  </a>
                  .
                </p>
              ) : null}
            </div>
          ) : null}
          {selected && selected.status === "ready" && !selected.voiceId ? (
            <button
              type="button"
              className="btn-ghost w-full"
              disabled={busy || !voiceId.trim()}
              onClick={() => void saveVoiceOnSelected()}
            >
              Save voice on selected ready creator
            </button>
          ) : null}
          <form className="space-y-2" onSubmit={uploadReference}>
            <p className="label">Reference photo / still</p>
            <input
              name="file"
              type="file"
              accept="image/jpeg,image/png,image/webp,video/*"
              className="text-xs"
              onChange={(e) => {
                setFileChosen(!!e.target.files?.length);
                if (!e.target.files?.length) setPhotoUrl("");
              }}
            />
            <button type="submit" className="btn-ghost w-full" disabled={busy}>
              Upload reference
            </button>
          </form>
          {fileChosen && !photoUrl ? (
            <p className="text-xs font-semibold text-amber-700">
              File selected — click Upload reference before Create or Provision.
            </p>
          ) : null}
          {photoUrl ? (
            <p className="truncate text-xs text-ink-mute">Uploaded: {photoUrl}</p>
          ) : null}
          <label className="flex items-start gap-2 text-sm">
            <input
              type="checkbox"
              className="mt-1"
              checked={consent}
              onChange={(e) => setConsent(e.target.checked)}
            />
            <span>
              I confirm I own this likeness or have written authorisation to create and use an AI
              avatar for marketing. I understand consent can be revoked.
            </span>
          </label>
          <button
            type="button"
            className="btn-signal w-full"
            disabled={
              busy ||
              !consent ||
              (heygenConfigured === true && (!photoUrl || !voiceId.trim()))
            }
            onClick={() => void registerCreator()}
          >
            Create AI Creator
          </button>
          {canProvision ? (
            <button
              type="button"
              className="btn-ghost w-full"
              disabled={busy || heygenConfigured === false}
              onClick={() => void provisionSelected()}
            >
              Provision avatar for selected creator
            </button>
          ) : null}
        </section>

        <section className="panel space-y-3 p-4">
          <h3 className="font-display text-base font-semibold">Registered creators</h3>
          {activeCreators.length ? (
            <ul className="space-y-2">
              {activeCreators.map((c) => (
                <li
                  key={c.id}
                  className="flex flex-wrap items-center justify-between gap-2 rounded-lg border border-ink/10 px-3 py-2 text-sm"
                >
                  <button
                    type="button"
                    className="text-left"
                    onClick={() => {
                      setSelectedId(c.id);
                      setError("");
                      if (c.voiceId) setVoiceId(c.voiceId);
                      if (creatorNeedsProvision(c)) {
                        setNote(
                          c.referenceMediaUrl || c.profilePhotoUrl
                            ? `Selected ${c.displayName} — click Provision avatar to finish HeyGen setup`
                            : `Selected ${c.displayName} — upload a reference photo, then Provision avatar`,
                        );
                      } else if (c.status === "ready" && !c.voiceId) {
                        setNote(
                          `Selected ${c.displayName} — pick a Voice (required), Save voice, then generate`,
                        );
                      }
                    }}
                  >
                    <span className="font-semibold">{c.displayName}</span>
                    <span className="block text-xs text-ink-mute">
                      {c.status}
                      {c.language ? ` · ${c.language}` : ""}
                      {selectedId === c.id ? " · selected" : ""}
                      {creatorNeedsProvision(c) ? " · needs provision" : ""}
                    </span>
                    {c.status === "failed" && c.errorMessage ? (
                      <span className="mt-1 block text-xs text-danger">
                        {formatAvatarJobError(c.errorMessage)}
                      </span>
                    ) : null}
                  </button>
                  <button
                    type="button"
                    className="text-xs font-semibold text-danger"
                    disabled={busy}
                    onClick={() => void revoke(c.id)}
                  >
                    Revoke
                  </button>
                </li>
              ))}
            </ul>
          ) : (
            <p className="text-sm text-ink-mute">
              No active creators. Complete the form on the left to register one.
            </p>
          )}
          {revokedCreators.length ? (
            <div className="space-y-2 border-t border-ink/10 pt-3">
              <p className="text-xs font-semibold uppercase tracking-wide text-ink-mute">Revoked</p>
              <ul className="space-y-1">
                {revokedCreators.map((c) => (
                  <li key={c.id} className="rounded-lg bg-mist/60 px-3 py-2 text-sm text-ink-mute">
                    <span className="font-semibold text-ink">{c.displayName}</span>
                    <span className="block text-xs">
                      revoked{c.language ? ` · ${c.language}` : ""} — create a new creator to continue
                    </span>
                  </li>
                ))}
              </ul>
            </div>
          ) : null}
        </section>
      </div>

      <section className="panel space-y-3 p-4">
        <h3 className="font-display text-base font-semibold">Generate presenter video</h3>
        <div className="grid gap-3 md:grid-cols-2">
          <select
            className="field"
            value={selectedId}
            onChange={(e) => setSelectedId(e.target.value)}
          >
            <option value="">Select creator</option>
            {activeCreators.map((c) => (
                <option key={c.id} value={c.id}>
                  {c.displayName} ({c.status})
                </option>
              ))}
          </select>
          <select
            className="field"
            value={propertyId}
            onChange={(e) => setPropertyId(e.target.value)}
          >
            <option value="">Property (optional)</option>
            {properties.map((p) => (
              <option key={p.id} value={p.id}>
                {p.name}
              </option>
            ))}
          </select>
        </div>
        <textarea
          className="field min-h-[100px]"
          placeholder={
            property
              ? `Script for ${property.name} using verified facts only…`
              : "Presenter script…"
          }
          value={script}
          onChange={(e) => setScript(e.target.value)}
        />
        <button
          type="button"
          className="btn-signal"
          disabled={
            busy ||
            heygenConfigured === false ||
            !selectedId ||
            !!(selected && creatorNeedsProvision(selected)) ||
            !(voiceId.trim() || selected?.voiceId)
          }
          onClick={() => void generatePresenterVideo()}
        >
          Generate with AI Creator
        </button>
        {selected && creatorNeedsProvision(selected) ? (
          <p className="text-xs text-ink-mute">
            Finish provisioning this creator before generating a presenter video.
          </p>
        ) : null}
        {selected?.status === "ready" && !(voiceId.trim() || selected.voiceId) ? (
          <p className="text-xs font-semibold text-amber-700">
            Pick a Voice above (required for photo avatars), optionally Save voice on selected
            creator, then generate.
          </p>
        ) : null}
        {job ? (
          <div className="rounded-lg bg-mist/80 p-3 text-sm">
            <p className="font-semibold">
              {job.jobType || "job"} · {job.status} · {job.progress}%
            </p>
            {job.status === "failed" && job.errorMessage ? (
              <p className="text-danger">{formatAvatarJobError(job.errorMessage)}</p>
            ) : null}
            {job.status === "processing" || job.status === "queued" ? (
              <p className="mt-1 text-xs text-ink-mute">
                HeyGen is rendering your presenter video — leave this tab open; the preview appears
                when ready (often 3–10 minutes).
              </p>
            ) : null}
          </div>
        ) : null}
        {previewUrl ? (
          <video className="max-h-[420px] w-full rounded-xl bg-black" src={previewUrl} controls playsInline />
        ) : null}
      </section>
    </div>
  );
}
