"use client";

import { useCallback, useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { api, ApiError } from "@/lib/api";
import type { Campaign, Property } from "@/lib/types";
import {
  canExportStudioAsset,
  exportBlockedReason,
  exportStudioAssetToWizard,
  mediaKindFromStudio,
  wizardUrlAfterExport,
  writeStudioHandoff,
} from "@/lib/studioWizard";
import type { Asset } from "./types";
import { ErrorBanner } from "@/components/ui";

type Props = {
  orgId: string;
  token: string;
  properties: Property[];
  campaigns: Campaign[];
};

export function LibraryWorkspace({ orgId, token, properties, campaigns }: Props) {
  const router = useRouter();
  const [items, setItems] = useState<Asset[]>([]);
  const [mediaKind, setMediaKind] = useState("");
  const [propertyId, setPropertyId] = useState("");
  const [campaignId, setCampaignId] = useState("");
  const [status, setStatus] = useState("");
  const [error, setError] = useState("");
  const [note, setNote] = useState("");
  const [busy, setBusy] = useState(false);
  const [exportingId, setExportingId] = useState<string | null>(null);
  const [active, setActive] = useState<Asset | null>(null);

  const reload = useCallback(async () => {
    const q = new URLSearchParams();
    if (mediaKind) q.set("mediaKind", mediaKind);
    if (propertyId) q.set("propertyId", propertyId);
    if (campaignId) q.set("campaignId", campaignId);
    if (status) q.set("status", status);
    const qs = q.toString();
    const res = await api<{ items: Asset[] }>(
      `/api/v1/orgs/${orgId}/creative-studio/assets${qs ? `?${qs}` : ""}`,
      { token },
    );
    setItems(res.items || []);
  }, [orgId, token, mediaKind, propertyId, campaignId, status]);

  useEffect(() => {
    void reload().catch((e) =>
      setError(e instanceof ApiError ? e.message : "Could not load library"),
    );
  }, [reload]);

  async function approve(asset: Asset) {
    setBusy(true);
    setError("");
    try {
      const a = await api<Asset>(
        `/api/v1/orgs/${orgId}/creative-studio/assets/${asset.id}/approve`,
        { method: "POST", token, body: {} },
      );
      setActive(a);
      setNote("Creative approved");
      await reload();
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Approve failed");
    } finally {
      setBusy(false);
    }
  }

  async function attach(asset: Asset) {
    if (!campaignId) {
      setError("Select a campaign filter (or campaign) to attach");
      return;
    }
    setBusy(true);
    try {
      const a = await api<Asset>(
        `/api/v1/orgs/${orgId}/creative-studio/assets/${asset.id}/attach-campaign`,
        { method: "POST", token, body: { campaignId } },
      );
      setActive(a);
      setNote("Attached to campaign");
      await reload();
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Attach failed");
    } finally {
      setBusy(false);
    }
  }

  async function sendToWizard(asset: Asset) {
    const blocked = exportBlockedReason(asset.status);
    if (blocked) {
      setError(blocked);
      return;
    }
    setError("");
    setNote("");
    setExportingId(asset.id);
    setBusy(true);
    try {
      setNote("Exporting approved creative for Campaign Wizard…");
      const exported = await exportStudioAssetToWizard({
        orgId,
        token,
        assetId: asset.id,
      });
      writeStudioHandoff(orgId, {
        studioAssetId: asset.id,
        mediaId: exported.mediaId,
        mediaType: exported.mediaType || mediaKindFromStudio(asset.mediaKind),
        propertyId: asset.propertyId || propertyId || undefined,
        campaignId: asset.campaignId || campaignId || undefined,
        assetName: asset.name || asset.headline || undefined,
        exportedAt: new Date().toISOString(),
      });
      setNote("Exported — opening Campaign Wizard…");
      router.push(wizardUrlAfterExport(orgId));
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Could not export to Campaign Wizard");
      setNote("");
    } finally {
      setExportingId(null);
      setBusy(false);
    }
  }

  return (
    <div className="space-y-4">
      {error ? <ErrorBanner message={error} /> : null}
      {note ? (
        <p className="rounded-xl bg-mist/80 px-4 py-2 text-sm font-semibold text-signal-dim">{note}</p>
      ) : null}

      <div className="panel grid gap-3 p-4 sm:grid-cols-2 lg:grid-cols-4">
        <div>
          <label className="label" htmlFor="lib-kind">
            Asset type
          </label>
          <select
            id="lib-kind"
            className="field"
            value={mediaKind}
            onChange={(e) => setMediaKind(e.target.value)}
          >
            <option value="">All</option>
            <option value="image">Images</option>
            <option value="video">Videos</option>
            <option value="presenter_video">Presenter videos</option>
            <option value="audio">Audio</option>
            <option value="brand">Brand assets</option>
            <option value="upload">Uploaded originals</option>
          </select>
        </div>
        <div>
          <label className="label" htmlFor="lib-prop">
            Property
          </label>
          <select
            id="lib-prop"
            className="field"
            value={propertyId}
            onChange={(e) => setPropertyId(e.target.value)}
          >
            <option value="">All</option>
            {properties.map((p) => (
              <option key={p.id} value={p.id}>
                {p.name}
              </option>
            ))}
          </select>
        </div>
        <div>
          <label className="label" htmlFor="lib-camp">
            Campaign
          </label>
          <select
            id="lib-camp"
            className="field"
            value={campaignId}
            onChange={(e) => setCampaignId(e.target.value)}
          >
            <option value="">All</option>
            {campaigns.map((c) => (
              <option key={c.id} value={c.id}>
                {c.name || c.id}
              </option>
            ))}
          </select>
        </div>
        <div>
          <label className="label" htmlFor="lib-status">
            Status
          </label>
          <select
            id="lib-status"
            className="field"
            value={status}
            onChange={(e) => setStatus(e.target.value)}
          >
            <option value="">All</option>
            <option value="draft">Draft</option>
            <option value="approved">Approved</option>
          </select>
        </div>
      </div>

      <div className="panel overflow-hidden">
        <div className="border-b border-ink/10 bg-gradient-to-br from-[#0878F9]/8 via-white to-transparent px-5 py-5 sm:px-6">
          <p className="text-xs font-bold uppercase tracking-[0.14em] text-signal-dim">
            Creative Library
          </p>
          <h2 className="mt-1 font-display text-xl font-bold text-ink">
            Approved and draft assets for this organisation
          </h2>
          <p className="mt-1 text-sm text-ink-mute">
            Filter by type, property, campaign, or status. Open an asset to approve or send it to the
            Campaign Wizard.
          </p>
        </div>
      </div>

      {!items.length ? (
        <div className="panel p-8 text-center">
          <p className="font-display text-lg font-semibold">Library is empty</p>
          <p className="mt-2 text-sm text-ink-mute">
            Generated and uploaded creatives for this organisation will appear here.
          </p>
        </div>
      ) : (
        <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
          {items.map((a) => {
            const media = a.videoUrl || a.imageUrl;
            return (
              <article key={a.id} className="panel overflow-hidden">
                <div className="aspect-video bg-mist">
                  {a.videoUrl ? (
                    <video src={a.videoUrl} className="h-full w-full object-cover" muted playsInline />
                  ) : a.imageUrl ? (
                    // eslint-disable-next-line @next/next/no-img-element
                    <img src={a.imageUrl} alt="" className="h-full w-full object-cover" />
                  ) : (
                    <div className="flex h-full items-center justify-center text-xs text-ink-mute">
                      No preview
                    </div>
                  )}
                </div>
                <div className="space-y-2 p-3">
                  <p className="truncate font-semibold">{a.name || a.headline || "Creative"}</p>
                  <p className="text-xs text-ink-mute">
                    {a.mediaKind || "image"} · {a.status}
                    {a.placement ? ` · ${a.placement}` : ""}
                    {a.source === "gemini-omni-raw" ? " · uncomposed raw" : ""}
                  </p>
                  <div className="flex flex-wrap gap-2">
                    <button
                      type="button"
                      className="btn-ghost px-2 py-1 text-xs"
                      onClick={() => setActive(a)}
                    >
                      Details
                    </button>
                    {a.status !== "approved" ? (
                      <button
                        type="button"
                        className="btn-ghost px-2 py-1 text-xs"
                        disabled={busy}
                        onClick={() => void approve(a)}
                      >
                        Approve
                      </button>
                    ) : null}
                    <button
                      type="button"
                      className="btn-ghost px-2 py-1 text-xs"
                      disabled={busy || !campaignId}
                      onClick={() => void attach(a)}
                    >
                      Attach
                    </button>
                    <button
                      type="button"
                      className="btn-signal px-2 py-1 text-xs"
                      disabled={busy || !canExportStudioAsset(a.status)}
                      title={
                        canExportStudioAsset(a.status)
                          ? "Export and open in Campaign Wizard"
                          : exportBlockedReason(a.status) || ""
                      }
                      onClick={() => void sendToWizard(a)}
                    >
                      {exportingId === a.id ? "Exporting…" : "Use in Wizard"}
                    </button>
                    {media ? (
                      <a
                        className="btn-ghost px-2 py-1 text-xs"
                        href={media}
                        target="_blank"
                        rel="noreferrer"
                      >
                        Download
                      </a>
                    ) : null}
                  </div>
                </div>
              </article>
            );
          })}
        </div>
      )}

      {active ? (
        <div className="panel p-4 text-sm">
          <p className="font-display text-base font-semibold">{active.name}</p>
          <p className="mt-1 text-ink-mute">{active.headline}</p>
          <p className="mt-2 whitespace-pre-wrap">{active.primaryText}</p>
          <p className="mt-2 text-xs text-ink-mute">
            CTA: {active.callToAction || "—"} · ID: {active.id}
          </p>
        </div>
      ) : null}
    </div>
  );
}
