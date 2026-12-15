"use client";

import { useCallback, useEffect, useState } from "react";
import { api, ApiError } from "@/lib/api";
import type { CreativeMedia } from "@/lib/creativeMedia";
import {
  canExportStudioAsset,
  creativeFromStudioExport,
  exportBlockedReason,
  exportStudioAssetToWizard,
  mediaKindFromStudio,
} from "@/lib/studioWizard";
import type { Asset } from "./types";
import { ErrorBanner } from "@/components/ui";

type Props = {
  orgId: string;
  token: string;
  /** When set, only show assets for this property (preserves Wizard context). */
  propertyId?: string;
  selectedStudioAssetId?: string;
  onSelected: (media: CreativeMedia, previewUrl?: string) => void;
  onBusyChange?: (label: string | null) => void;
};

/**
 * Pick an approved Creative Studio asset, export it to lo_media_assets, and hand mediaId to the
 * Wizard. Unapproved assets are listed but cannot be exported.
 */
export function StudioAssetPicker({
  orgId,
  token,
  propertyId,
  selectedStudioAssetId,
  onSelected,
  onBusyChange,
}: Props) {
  const [items, setItems] = useState<Asset[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [exportingId, setExportingId] = useState<string | null>(null);

  const reload = useCallback(async () => {
    const q = new URLSearchParams();
    q.set("status", "approved");
    if (propertyId) q.set("propertyId", propertyId);
    const res = await api<{ items: Asset[] }>(
      `/api/v1/orgs/${orgId}/creative-studio/assets?${q.toString()}`,
      { token },
    );
    setItems(res.items || []);
  }, [orgId, token, propertyId]);

  useEffect(() => {
    setLoading(true);
    setError("");
    void reload()
      .catch((e) =>
        setError(e instanceof ApiError ? e.message : "Could not load Studio creatives"),
      )
      .finally(() => setLoading(false));
  }, [reload]);

  async function select(asset: Asset) {
    const blocked = exportBlockedReason(asset.status);
    if (blocked) {
      setError(blocked);
      return;
    }
    setError("");
    setExportingId(asset.id);
    onBusyChange?.("Exporting Studio creative for Meta…");
    try {
      const exported = await exportStudioAssetToWizard({
        orgId,
        token,
        assetId: asset.id,
      });
      const media = creativeFromStudioExport({
        mediaId: exported.mediaId,
        mediaType: exported.mediaType,
        studioAssetId: asset.id,
        fileName: asset.name || asset.headline || undefined,
      });
      const preview = asset.videoUrl || asset.imageUrl || undefined;
      onSelected(media, preview);
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Could not export Studio creative");
    } finally {
      setExportingId(null);
      onBusyChange?.(null);
    }
  }

  return (
    <div className="space-y-3 rounded-2xl border border-ink/10 bg-white p-4">
      <div>
        <p className="text-sm font-bold">Approved Creative Studio assets</p>
        <p className="mt-0.5 text-xs text-ink-mute">
          Export copies the approved file into campaign media, then Meta publish uses the existing
          Wizard path.
          {propertyId ? " Showing assets for this property." : ""}
        </p>
      </div>

      {error ? <ErrorBanner message={error} /> : null}

      {loading ? (
        <p className="text-sm text-ink-mute">Loading approved creatives…</p>
      ) : !items.length ? (
        <p className="text-sm text-ink-mute">
          No approved Studio creatives yet. Approve one in Creative Library first.
        </p>
      ) : (
        <ul className="max-h-64 space-y-2 overflow-y-auto">
          {items.map((a) => {
            const approved = canExportStudioAsset(a.status);
            const selected = selectedStudioAssetId === a.id;
            const busy = exportingId === a.id;
            const kind = mediaKindFromStudio(a.mediaKind);
            return (
              <li
                key={a.id}
                className={`flex items-center gap-3 rounded-xl border px-3 py-2 ${
                  selected ? "border-signal-dim bg-signal/10" : "border-ink/10"
                }`}
              >
                <div className="h-12 w-12 shrink-0 overflow-hidden rounded-lg bg-mist">
                  {a.videoUrl || kind === "video" ? (
                    a.videoUrl ? (
                      <video src={a.videoUrl} className="h-full w-full object-cover" muted playsInline />
                    ) : (
                      <div className="flex h-full items-center justify-center text-[10px] text-ink-mute">
                        Video
                      </div>
                    )
                  ) : a.imageUrl ? (
                    // eslint-disable-next-line @next/next/no-img-element
                    <img src={a.imageUrl} alt="" className="h-full w-full object-cover" />
                  ) : (
                    <div className="flex h-full items-center justify-center text-[10px] text-ink-mute">
                      —
                    </div>
                  )}
                </div>
                <div className="min-w-0 flex-1">
                  <p className="truncate text-sm font-semibold">{a.name || a.headline || "Creative"}</p>
                  <p className="text-xs text-ink-mute">
                    {kind} · {a.status}
                    {a.placement ? ` · ${a.placement}` : ""}
                  </p>
                </div>
                <button
                  type="button"
                  className="btn-ghost shrink-0 px-2 py-1 text-xs"
                  disabled={!approved || exportingId !== null}
                  title={approved ? "Export and use in this campaign" : exportBlockedReason(a.status) || ""}
                  onClick={() => void select(a)}
                >
                  {busy ? "Exporting…" : selected ? "Selected" : "Use"}
                </button>
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}
