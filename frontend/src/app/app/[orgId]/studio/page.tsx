"use client";

import { FormEvent, useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { useParams, useRouter, useSearchParams } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { Campaign, Property } from "@/lib/types";
import { startJobPoller } from "@/lib/jobPoll";
import { parseStudioWorkspace, studioWorkspaceHref } from "@/lib/studioWorkspace";
import { ErrorBanner, PageHeader } from "@/components/ui";
import { StudioHome } from "@/components/studio/StudioHome";
import { VideosWorkspace } from "@/components/studio/VideosWorkspace";
import { CreatorsWorkspace } from "@/components/studio/CreatorsWorkspace";
import { LibraryWorkspace } from "@/components/studio/LibraryWorkspace";
import {
  PLACEMENTS,
  fileToBase64,
  type Asset,
  type AiJob,
  type CopyItem,
  type StudioOverview,
  type StudioWorkspace,
  type UsageReport,
  type Version,
} from "@/components/studio/types";
import clsx from "clsx";

const WORKSPACES: { id: StudioWorkspace; label: string }[] = [
  { id: "home", label: "Home" },
  { id: "images", label: "Images" },
  { id: "videos", label: "Videos" },
  { id: "creators", label: "AI Creator" },
  { id: "library", label: "Creative Library" },
];

export default function StudioPage() {
  const { orgId } = useParams<{ orgId: string }>();
  const router = useRouter();
  const searchParams = useSearchParams();
  const { token } = useAuth();
  const [workspace, setWorkspace] = useState<StudioWorkspace>("home");
  const [aiReady, setAiReady] = useState<boolean | null>(null);
  const [geminiConfigured, setGeminiConfigured] = useState<boolean | null>(null);
  const [heygenConfigured, setHeygenConfigured] = useState<boolean | null>(null);
  const [overview, setOverview] = useState<StudioOverview | null>(null);
  const [overviewLoading, setOverviewLoading] = useState(true);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [properties, setProperties] = useState<Property[]>([]);
  const [campaigns, setCampaigns] = useState<Campaign[]>([]);
  const [propertyId, setPropertyId] = useState("");
  const [campaignId, setCampaignId] = useState("");
  const [tone, setTone] = useState("professional");
  const [placement, setPlacement] = useState("facebook_feed");
  const [concepts, setConcepts] = useState<CopyItem[]>([]);
  const [selected, setSelected] = useState<CopyItem | null>(null);
  const [assets, setAssets] = useState<Asset[]>([]);
  const [activeAsset, setActiveAsset] = useState<Asset | null>(null);
  const [versions, setVersions] = useState<Version[]>([]);
  const [imagePrompt, setImagePrompt] = useState("");
  const [editInstruction, setEditInstruction] = useState("");
  const [job, setJob] = useState<AiJob | null>(null);
  const [jobPreviewUrl, setJobPreviewUrl] = useState("");
  const [usage, setUsage] = useState<UsageReport | null>(null);
  const [uploadUrl, setUploadUrl] = useState("");
  const [note, setNote] = useState("");

  const selectedProperty = properties.find((p) => p.id === propertyId);

  const navigateWorkspace = useCallback(
    (ws: StudioWorkspace) => {
      setWorkspace(ws);
      router.replace(studioWorkspaceHref(orgId, ws), { scroll: false });
    },
    [orgId, router],
  );

  useEffect(() => {
    const fromQuery = parseStudioWorkspace(searchParams.get("ws"));
    if (fromQuery) setWorkspace(fromQuery);
  }, [searchParams]);

  const reloadAssets = useCallback(async () => {
    if (!token) return;
    const res = await api<{ items: Asset[] }>(`/api/v1/orgs/${orgId}/creative-studio/assets`, {
      token,
    });
    setAssets(res.items || []);
  }, [orgId, token]);

  const reloadOverview = useCallback(async () => {
    if (!token) return;
    setOverviewLoading(true);
    try {
      const ov = await api<StudioOverview>(`/api/v1/orgs/${orgId}/creative-studio/overview`, {
        token,
      });
      setOverview(ov);
      setGeminiConfigured(ov.providers?.geminiVideoConfigured ?? null);
      setHeygenConfigured(ov.providers?.heygenConfigured ?? null);
      if (ov.usage) setUsage(ov.usage);
      if (typeof ov.providers?.openaiConfigured === "boolean") {
        setAiReady(ov.providers.openaiConfigured);
      }
    } catch {
      setOverview(null);
    } finally {
      setOverviewLoading(false);
    }
  }, [orgId, token]);

  useEffect(() => {
    if (!token) return;
    api<{ configured: boolean }>(`/api/v1/orgs/${orgId}/ai/status`, { token })
      .then((s) => setAiReady(s.configured))
      .catch(() => setAiReady(false));
    api<{ items: Property[] }>(`/api/v1/orgs/${orgId}/properties`, { token })
      .then((r) => setProperties(r.items || []))
      .catch(() => setProperties([]));
    api<{ items: Campaign[] }>(`/api/v1/orgs/${orgId}/campaigns`, { token })
      .then((r) => setCampaigns(r.items || []))
      .catch(() => setCampaigns([]));
    api<UsageReport>(`/api/v1/orgs/${orgId}/ai/usage`, { token })
      .then(setUsage)
      .catch(() => setUsage(null));
    void reloadAssets();
    void reloadOverview();
  }, [orgId, token, reloadAssets, reloadOverview]);

  useEffect(() => {
    if (!job || !token) return;
    if (job.status === "completed" || job.status === "failed") return;
    const stop = startJobPoller<AiJob & { assetId?: string }>({
      path: `/api/v1/orgs/${orgId}/creative-studio/images/jobs/${job.id}`,
      token,
      baseMs: 3500,
      maxMs: 45_000,
      onJob: (j) => {
        setJob(j);
        if (j.status === "completed") {
          void (async () => {
            try {
              const result = JSON.parse(j.resultJson || "{}") as {
                url?: string;
                assetId?: string;
              };
              if (result.url) {
                setJobPreviewUrl(result.url);
              }
              const assetId = result.assetId || j.assetId;
              if (assetId) {
                const list = await api<{ items: Asset[] }>(
                  `/api/v1/orgs/${orgId}/creative-studio/assets`,
                  { token },
                );
                const match = (list.items || []).find((a) => a.id === assetId);
                if (match) {
                  setActiveAsset(match);
                  setJobPreviewUrl(match.imageUrl || result.url || "");
                } else if (result.url) {
                  setActiveAsset({
                    id: assetId,
                    name: "Generated image",
                    placement,
                    imageUrl: result.url,
                    mediaKind: "image",
                    status: "draft",
                    headline: selected?.headline,
                    primaryText: selected?.primaryText,
                    callToAction: selected?.callToAction,
                  });
                }
              }
              setNote("Image ready — saved to Creative Library");
              await reloadAssets();
              await reloadOverview();
            } catch {
              /* ignore */
            }
          })();
        } else if (j.status === "failed") {
          setError(j.errorMessage || "Image generation failed");
        }
      },
      onTransientError: (err) => {
        if (err.cloudflareChallenge || err.status === 429) {
          setNote("Waiting on edge rate limit — image job still running; retrying…");
        }
      },
    });
    return stop;
  }, [
    job,
    token,
    orgId,
    placement,
    selected?.headline,
    selected?.primaryText,
    selected?.callToAction,
    reloadAssets,
    reloadOverview,
  ]);

  async function refineCopy(instruction: string) {
    if (!token || !selected) return;
    setBusy(true);
    setError("");
    try {
      const res = await api<{
        item: {
          headline?: string;
          primaryText?: string;
          description?: string;
          callToAction?: string;
          changeSummary?: string;
        };
        predictionNote?: string;
      }>(`/api/v1/orgs/${orgId}/creative-studio/copy/refine`, {
        method: "POST",
        token,
        body: {
          instruction,
          headline: selected.headline,
          primaryText: selected.primaryText,
          description: selected.description,
          callToAction: selected.callToAction,
          verifiedFacts: [
            selectedProperty?.name,
            selectedProperty?.location,
            selectedProperty?.priceLabel,
            selectedProperty?.reraNumber,
            selectedProperty?.amenities,
          ]
            .filter(Boolean)
            .join("; "),
        },
      });
      setSelected({
        ...selected,
        headline: res.item.headline || selected.headline,
        primaryText: res.item.primaryText || selected.primaryText,
        description: res.item.description || selected.description,
        callToAction: res.item.callToAction || selected.callToAction,
      });
      setNote(
        res.predictionNote || res.item.changeSummary || "Copy refined — review facts before publish.",
      );
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Refine failed");
    } finally {
      setBusy(false);
    }
  }

  async function generateCopy() {
    if (!token) return;
    setBusy(true);
    setError("");
    setNote("");
    try {
      const res = await api<{ items: CopyItem[]; note: string; provider: string; model: string }>(
        `/api/v1/orgs/${orgId}/creative-studio/copy`,
        {
          method: "POST",
          token,
          body: {
            propertyName: selectedProperty?.name || "Property",
            location: selectedProperty?.location || "",
            tone,
            placement,
            variations: 4,
            campaignId: campaignId || undefined,
            propertyId: propertyId || undefined,
            verifiedFacts: [
              selectedProperty?.name,
              selectedProperty?.location,
              selectedProperty?.priceLabel,
              selectedProperty?.reraNumber,
              selectedProperty?.amenities,
              selectedProperty?.description,
            ]
              .filter(Boolean)
              .join(" · "),
          },
          timeoutMs: 90000,
        },
      );
      setConcepts(res.items || []);
      setSelected(res.items?.[0] || null);
      setNote(`${res.note} · ${res.provider}/${res.model}`);
      const u = await api<UsageReport>(`/api/v1/orgs/${orgId}/ai/usage`, { token });
      setUsage(u);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Copy generation failed");
    } finally {
      setBusy(false);
    }
  }

  async function saveSelected() {
    if (!token || !selected) return;
    setBusy(true);
    setError("");
    try {
      const asset = await api<Asset>(`/api/v1/orgs/${orgId}/creative-studio/assets`, {
        method: "POST",
        token,
        body: {
          name: `${selectedProperty?.name || "Creative"} · ${selected.headline}`,
          placement,
          primaryText: selected.primaryText,
          headline: selected.headline,
          description: selected.description,
          callToAction: selected.callToAction,
          imageUrl: activeAsset?.imageUrl || uploadUrl || undefined,
          campaignId: campaignId || undefined,
          propertyId: propertyId || undefined,
          source: selected.source || "studio",
        },
      });
      setActiveAsset(asset);
      await reloadAssets();
      await reloadOverview();
      setNote("Creative saved as draft version 1");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Save failed");
    } finally {
      setBusy(false);
    }
  }

  async function enqueueImage(edit = false) {
    if (!token) return;
    setBusy(true);
    setError("");
    try {
      const prompt =
        imagePrompt ||
        `Professional real estate advertising visual for ${selectedProperty?.name || "property"} in ${selectedProperty?.location || "India"}. Clean, premium, no invented amenities. Clearly advertising creative, not documentary property photography.`;
      const j = await api<AiJob>(`/api/v1/orgs/${orgId}/creative-studio/images/jobs`, {
        method: "POST",
        token,
        body: {
          jobType: edit ? "image_edit" : "image_generate",
          prompt,
          editInstruction: edit ? editInstruction : "",
          referenceImageUrl: uploadUrl || activeAsset?.imageUrl || "",
          assetId: activeAsset?.id,
          propertyId: propertyId || undefined,
          campaignId: campaignId || undefined,
          placement,
          headline: selected?.headline || selectedProperty?.name || "AI generated image",
          primaryText: selected?.primaryText || "",
          name: selectedProperty?.name
            ? `${selectedProperty.name} · studio image`
            : undefined,
          idempotencyKey: `${orgId}-${Date.now()}-${edit ? "edit" : "gen"}`,
          // GPT image models: 1024x1024 / 1536x1024 / 1024x1536 (not legacy 1792x1024).
          size:
            placement.includes("stories") || placement.includes("reels") || placement.includes("landscape")
              ? placement.includes("landscape")
                ? "1536x1024"
                : "1024x1536"
              : "1024x1024",
        },
      });
      setJob(j);
      setJobPreviewUrl("");
      setNote("Image job queued — processing in the background");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Image job failed to queue");
    } finally {
      setBusy(false);
    }
  }

  async function uploadPhoto(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!token) return;
    const fd = new FormData(e.currentTarget);
    const file = fd.get("file");
    if (!(file instanceof File) || !file.size) {
      setError("Choose a property photo to upload");
      return;
    }
    setBusy(true);
    setError("");
    try {
      const dataBase64 = await fileToBase64(file);
      const data = await api<{ ok: boolean; url?: string; path?: string }>(
        `/api/v1/orgs/${orgId}/media/upload`,
        {
          method: "POST",
          token,
          body: {
            filename: file.name,
            contentType: file.type || "image/jpeg",
            folder: "property-photos",
            propertyId: propertyId || undefined,
            dataBase64,
          },
          timeoutMs: 60000,
        },
      );
      if (!data.url) throw new Error("Upload returned no URL");
      setUploadUrl(data.url);
      setNote("Property photo uploaded to storage (original preserved)");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : err instanceof Error ? err.message : "Upload failed");
    } finally {
      setBusy(false);
    }
  }

  async function loadVersions(assetId: string) {
    if (!token) return;
    const res = await api<{ items: Version[] }>(
      `/api/v1/orgs/${orgId}/creative-studio/assets/${assetId}/versions`,
      { token },
    );
    setVersions(res.items || []);
  }

  async function approveAsset() {
    if (!token || !activeAsset) return;
    setBusy(true);
    try {
      const a = await api<Asset>(
        `/api/v1/orgs/${orgId}/creative-studio/assets/${activeAsset.id}/approve`,
        { method: "POST", token, body: {} },
      );
      setActiveAsset(a);
      await reloadAssets();
      setNote("Creative approved");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Approve failed");
    } finally {
      setBusy(false);
    }
  }

  async function attachToCampaign() {
    if (!token || !activeAsset || !campaignId) return;
    setBusy(true);
    try {
      const a = await api<Asset>(
        `/api/v1/orgs/${orgId}/creative-studio/assets/${activeAsset.id}/attach-campaign`,
        { method: "POST", token, body: { campaignId } },
      );
      setActiveAsset(a);
      setNote("Approved creative linked to campaign");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Attach failed");
    } finally {
      setBusy(false);
    }
  }

  async function restoreVersion(versionId: string) {
    if (!token || !activeAsset) return;
    setBusy(true);
    try {
      const a = await api<Asset>(
        `/api/v1/orgs/${orgId}/creative-studio/assets/${activeAsset.id}/restore/${versionId}`,
        { method: "POST", token, body: {} },
      );
      setActiveAsset(a);
      setSelected({
        id: a.id,
        primaryText: a.primaryText || "",
        headline: a.headline || "",
        description: a.description || "",
        callToAction: a.callToAction || "LEARN_MORE",
      });
      await loadVersions(a.id);
      setNote("Version restored");
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Restore failed");
    } finally {
      setBusy(false);
    }
  }

  const preview = selected || {
    primaryText: activeAsset?.primaryText || "",
    headline: activeAsset?.headline || "Headline",
    description: activeAsset?.description || "",
    callToAction: activeAsset?.callToAction || "Learn more",
    id: "preview",
  };
  const imageSrc = activeAsset?.imageUrl || jobPreviewUrl || uploadUrl || "";

  return (
    <div className="animate-rise space-y-5">
      <PageHeader
        title="Creative Studio"
        subtitle="Images, videos, AI creators, and an approval-ready library for Meta campaigns."
      />

      <nav className="flex flex-wrap gap-1 rounded-xl border border-ink/10 bg-white p-1 shadow-sm">
        {WORKSPACES.map((w) => (
          <button
            key={w.id}
            type="button"
            className={clsx(
              "rounded-lg px-3 py-2 text-sm font-semibold transition",
              workspace === w.id
                ? "bg-[#0878F9] text-white"
                : "text-ink-mute hover:bg-mist hover:text-ink",
            )}
            onClick={() => {
              setError("");
              setNote("");
              navigateWorkspace(w.id);
              if (w.id === "home") void reloadOverview();
            }}
          >
            {w.label}
          </button>
        ))}
      </nav>

      {aiReady === false && (workspace === "images" || workspace === "home") ? (
        <div className="panel space-y-3 p-5">
          <p className="font-display text-xl font-semibold">AI configuration required</p>
          <p className="text-sm text-ink-mute">
            Add an organization or personal API key before provider generation. Platform keys are not
            used unless LeadOrbit-managed AI is explicitly entitled.
          </p>
          <Link className="btn-signal inline-flex" href={`/app/${orgId}/settings/ai`}>
            Configure AI Providers
          </Link>
        </div>
      ) : null}

      {error && workspace === "images" ? <ErrorBanner message={error} /> : null}
      {note && workspace === "images" ? (
        <p className="rounded-xl bg-mist/80 px-4 py-2 text-sm font-semibold text-signal-dim">{note}</p>
      ) : null}

      {workspace === "home" && token ? (
        <StudioHome
          orgId={orgId}
          overview={overview}
          properties={properties}
          campaigns={campaigns}
          loading={overviewLoading}
          onNavigate={navigateWorkspace}
        />
      ) : null}

      {workspace === "videos" && token ? (
        <VideosWorkspace
          orgId={orgId}
          token={token}
          properties={properties}
          campaigns={campaigns}
          geminiConfigured={geminiConfigured}
          onAssetCreated={() => {
            void reloadAssets();
            void reloadOverview();
          }}
        />
      ) : null}

      {workspace === "creators" && token ? (
        <CreatorsWorkspace
          orgId={orgId}
          token={token}
          properties={properties}
          heygenConfigured={heygenConfigured}
        />
      ) : null}

      {workspace === "library" && token ? (
        <LibraryWorkspace
          orgId={orgId}
          token={token}
          properties={properties}
          campaigns={campaigns}
        />
      ) : null}

      {workspace === "images" ? (
        <>
          {usage ? (
            <div className="panel flex flex-wrap gap-4 p-4 text-sm">
              <div>
                <p className="label">Requests this month</p>
                <p className="font-semibold">
                  {usage.requestsThisMonth} / {usage.limits.monthlyRequestLimit}
                </p>
              </div>
              <div>
                <p className="label">Image ops</p>
                <p className="font-semibold">
                  {usage.imagesThisMonth} / {usage.limits.monthlyImageLimit}
                </p>
              </div>
              <div>
                <p className="label">Est. cost (not invoice)</p>
                <p className="font-semibold">${usage.estimatedCostUsdThisMonth.toFixed(4)}</p>
              </div>
              {usage.alert ? (
                <p className="font-semibold text-amber-800">Approaching monthly limit</p>
              ) : null}
            </div>
          ) : null}

          <div className="grid gap-4 md:grid-cols-[260px_minmax(0,1fr)] xl:grid-cols-[280px_minmax(0,1fr)_300px]">
            <aside className="panel min-w-0 space-y-4 p-4">
              <p className="label">Creative brief</p>
              <div>
                <label className="label" htmlFor="prop">
                  Property
                </label>
                <select
                  id="prop"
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
                <label className="label" htmlFor="camp">
                  Campaign (optional)
                </label>
                <select
                  id="camp"
                  className="field"
                  value={campaignId}
                  onChange={(e) => setCampaignId(e.target.value)}
                >
                  <option value="">None</option>
                  {campaigns.map((c) => (
                    <option key={c.id} value={c.id}>
                      {c.name || c.id}
                    </option>
                  ))}
                </select>
              </div>
              <div>
                <p className="label">Tone</p>
                <div className="flex flex-wrap gap-1">
                  {["professional", "premium", "modern", "family-oriented", "investment-focused"].map(
                    (t) => (
                      <button
                        key={t}
                        type="button"
                        className={clsx(
                          "rounded-full border px-2 py-1 text-xs font-semibold",
                          tone === t ? "border-signal bg-signal-dim text-white" : "border-ink/20",
                        )}
                        onClick={() => setTone(t)}
                      >
                        {t}
                      </button>
                    ),
                  )}
                </div>
              </div>
              <div>
                <p className="label">Placement / format</p>
                <select
                  className="field"
                  value={placement}
                  onChange={(e) => setPlacement(e.target.value)}
                >
                  {PLACEMENTS.map((p) => (
                    <option key={p.id} value={p.id}>
                      {p.label}
                    </option>
                  ))}
                </select>
              </div>
              <button
                type="button"
                className="btn-signal w-full"
                disabled={busy || aiReady === false}
                onClick={() => void generateCopy()}
              >
                {busy ? "Working…" : "Generate 3–5 concepts"}
              </button>
              <form className="space-y-2 border-t border-ink/10 pt-3" onSubmit={uploadPhoto}>
                <p className="label">Reference / property photo</p>
                <input
                  name="file"
                  type="file"
                  accept="image/jpeg,image/png,image/webp"
                  className="text-xs"
                />
                <button type="submit" className="btn-ghost w-full" disabled={busy}>
                  Upload original
                </button>
              </form>
              {selectedProperty ? (
                <div className="rounded-lg bg-mist/70 p-3 text-xs">
                  <p className="font-semibold">{selectedProperty.name}</p>
                  <p className="text-ink-mute">{selectedProperty.location}</p>
                  <p className="text-ink-mute">{selectedProperty.priceLabel}</p>
                </div>
              ) : null}
            </aside>

            <section className="min-w-0 space-y-4">
              <div className="panel overflow-hidden">
                <div className="flex flex-wrap gap-2 border-b border-ink/10 px-4 py-3">
                  {PLACEMENTS.map((p) => (
                    <button
                      key={p.id}
                      type="button"
                      className={clsx(
                        "rounded-full px-3 py-1 text-xs font-semibold",
                        placement === p.id ? "bg-signal-dim text-white" : "bg-mist",
                      )}
                      onClick={() => setPlacement(p.id)}
                    >
                      {p.label}
                    </button>
                  ))}
                  <span className="ml-auto text-[11px] text-ink-mute">Placement preview</span>
                </div>
                <div className="flex justify-center bg-[#0f172a]/5 p-3 sm:p-6">
                  <div
                    className="overflow-hidden rounded-xl border border-ink/10 bg-white shadow-sm"
                    style={{
                      width: PLACEMENTS.find((p) => p.id === placement)?.w || 320,
                      maxWidth: "100%",
                      minHeight: PLACEMENTS.find((p) => p.id === placement)?.h || 400,
                    }}
                  >
                    {imageSrc ? (
                      // eslint-disable-next-line @next/next/no-img-element
                      <img src={imageSrc} alt="Creative" className="h-40 w-full object-cover" />
                    ) : (
                      <div className="flex h-40 items-center justify-center bg-slate-800 text-xs text-white">
                        Image preview
                      </div>
                    )}
                    <div className="space-y-2 p-3 text-sm">
                      <p className="font-bold leading-snug">{preview.headline}</p>
                      <p className="leading-relaxed text-ink-mute">{preview.primaryText}</p>
                      <span className="inline-block rounded-full bg-signal-dim px-3 py-1 text-xs font-bold text-white">
                        {preview.callToAction}
                      </span>
                    </div>
                  </div>
                </div>
              </div>

              {concepts.length ? (
                <div className="grid gap-3 sm:grid-cols-2">
                  {concepts.map((c) => (
                    <button
                      key={c.id}
                      type="button"
                      onClick={() => setSelected(c)}
                      className={clsx(
                        "panel p-4 text-left text-sm",
                        selected?.id === c.id ? "ring-2 ring-signal" : "",
                      )}
                    >
                      <p className="text-xs font-bold uppercase text-ink-mute">
                        {c.concept || c.id}
                      </p>
                      <p className="mt-1 font-semibold">{c.headline}</p>
                      <p className="mt-1 line-clamp-3 text-ink-mute">{c.primaryText}</p>
                    </button>
                  ))}
                </div>
              ) : (
                <div className="panel p-6 text-sm text-ink-mute">
                  Generate concepts to compare headlines, captions, and CTAs. Prices and logos stay in
                  the deterministic preview layer — not baked into AI image pixels.
                </div>
              )}
            </section>

            <aside className="panel min-w-0 space-y-4 p-4 md:col-span-2 xl:col-span-1">
              <p className="label">Copy editor</p>
              {selected ? (
                <>
                  <input
                    className="field"
                    value={selected.headline}
                    onChange={(e) => setSelected({ ...selected, headline: e.target.value })}
                  />
                  <textarea
                    className="field min-h-[90px]"
                    value={selected.primaryText}
                    onChange={(e) => setSelected({ ...selected, primaryText: e.target.value })}
                  />
                  <textarea
                    className="field min-h-[60px]"
                    value={selected.description}
                    onChange={(e) => setSelected({ ...selected, description: e.target.value })}
                  />
                  <input
                    className="field"
                    value={selected.callToAction}
                    onChange={(e) => setSelected({ ...selected, callToAction: e.target.value })}
                  />
                  <div className="flex flex-wrap gap-1.5">
                    {[
                      "Make this more luxurious",
                      "Highlight the property price",
                      "Change the headline",
                      "Make the design more premium",
                      "Generate another variation",
                    ].map((instruction) => (
                      <button
                        key={instruction}
                        type="button"
                        className="btn-ghost px-2 py-1 text-[11px]"
                        disabled={busy || aiReady === false}
                        onClick={() => void refineCopy(instruction)}
                      >
                        {instruction}
                      </button>
                    ))}
                  </div>
                  <button
                    type="button"
                    className="btn-signal w-full"
                    disabled={busy}
                    onClick={() => void saveSelected()}
                  >
                    Save to library
                  </button>
                </>
              ) : (
                <p className="text-sm text-ink-mute">Generate concepts to edit copy.</p>
              )}

              <div className="space-y-2 border-t border-ink/10 pt-3">
                <p className="label">Image generation (background job)</p>
                <textarea
                  className="field min-h-[70px] text-xs"
                  placeholder="Image brief — do not invent amenities"
                  value={imagePrompt}
                  onChange={(e) => setImagePrompt(e.target.value)}
                />
                <button
                  type="button"
                  className="btn-ghost w-full"
                  disabled={busy || aiReady === false}
                  onClick={() => void enqueueImage(false)}
                >
                  Generate image
                </button>
                <input
                  className="field text-xs"
                  placeholder="Edit with AI instruction"
                  value={editInstruction}
                  onChange={(e) => setEditInstruction(e.target.value)}
                />
                <button
                  type="button"
                  className="btn-ghost w-full"
                  disabled={busy || aiReady === false || !editInstruction}
                  onClick={() => void enqueueImage(true)}
                >
                  Edit image with AI
                </button>
                {job ? (
                  <div className="rounded-lg bg-mist/80 p-3 text-xs">
                    <p className="font-semibold">
                      Job {job.status} · {job.progress}%
                    </p>
                    {job.errorMessage ? <p className="text-danger">{job.errorMessage}</p> : null}
                    {(jobPreviewUrl || activeAsset?.imageUrl) && job.status === "completed" ? (
                      // eslint-disable-next-line @next/next/no-img-element
                      <img
                        src={jobPreviewUrl || activeAsset?.imageUrl || ""}
                        alt="Generated creative"
                        className="mt-2 max-h-40 w-full rounded-lg object-cover"
                      />
                    ) : null}
                    {job.status === "completed" ? (
                      <button
                        type="button"
                        className="mt-2 text-xs font-semibold text-signal-dim"
                        onClick={() => navigateWorkspace("library")}
                      >
                        Open in Creative Library
                      </button>
                    ) : null}
                  </div>
                ) : null}
              </div>

              <div className="space-y-2 border-t border-ink/10 pt-3">
                <p className="label">Recent image assets</p>
                <ul className="max-h-40 space-y-1 overflow-y-auto text-xs">
                  {assets
                    .filter((a) => !a.mediaKind || a.mediaKind === "image")
                    .map((a) => (
                      <li key={a.id}>
                        <button
                          type="button"
                          className="w-full rounded-lg border border-ink/10 px-2 py-1.5 text-left hover:border-signal"
                          onClick={() => {
                            setActiveAsset(a);
                            setSelected({
                              id: a.id,
                              primaryText: a.primaryText || "",
                              headline: a.headline || "",
                              description: a.description || "",
                              callToAction: a.callToAction || "LEARN_MORE",
                            });
                            void loadVersions(a.id);
                          }}
                        >
                          <span className="font-semibold">{a.name}</span>
                          <span className="block text-ink-mute">{a.status}</span>
                        </button>
                      </li>
                    ))}
                </ul>
                {activeAsset ? (
                  <div className="flex flex-wrap gap-2">
                    <button
                      type="button"
                      className="btn-signal"
                      disabled={busy}
                      onClick={() => void approveAsset()}
                    >
                      Approve
                    </button>
                    <button
                      type="button"
                      className="btn-ghost"
                      disabled={busy || !campaignId}
                      onClick={() => void attachToCampaign()}
                    >
                      Save to campaign
                    </button>
                  </div>
                ) : null}
                {versions.length ? (
                  <div>
                    <p className="label">Versions</p>
                    <ul className="space-y-1 text-xs">
                      {versions.map((v) => (
                        <li key={v.id} className="flex justify-between gap-2">
                          <span>
                            v{v.versionNum} · {v.headline}
                          </span>
                          <button
                            type="button"
                            className="font-semibold text-signal-dim"
                            onClick={() => void restoreVersion(v.id)}
                          >
                            Restore
                          </button>
                        </li>
                      ))}
                    </ul>
                  </div>
                ) : null}
              </div>
            </aside>
          </div>
        </>
      ) : null}

      <p className="text-xs text-ink-mute">
        Wizard shortcut:{" "}
        <Link className="font-semibold text-signal-dim" href={`/app/${orgId}/wizard`}>
          Campaign Wizard
        </Link>{" "}
        · Usage & keys:{" "}
        <Link className="font-semibold text-signal-dim" href={`/app/${orgId}/settings/ai`}>
          AI settings
        </Link>
      </p>
    </div>
  );
}
