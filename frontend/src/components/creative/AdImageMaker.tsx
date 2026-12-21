"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import clsx from "clsx";
import { ApiError } from "@/lib/api";
import type { WizardBrief } from "@/lib/campaignWizard";
import { type CreativeMedia, uploadCreativeMedia } from "@/lib/creativeMedia";
import { AdTextEditor } from "@/components/creative/AdTextEditor";
import { AD_FONTS as FONTS, loadAdFonts } from "@/components/creative/adFonts";
import {
  AD_HEIGHT,
  AD_WIDTH,
  type AdDesign,
  type AdTextEdits,
  type Palette,
  adTextFor,
  applyTextEdits,
  designsToTest,
  drawAdImage,
  loadImage,
  normalizeImageFile,
  paletteFromPhoto,
  renderAdImageFile,
  renderStoryImageFile,
  suggestDesigns,
} from "@/lib/adImage";
import { imageTextBlocked } from "@/lib/adRules";
import { BrandStrip, useAdBrand } from "./BrandStrip";

type Props = {
  orgId: string;
  token: string | null;
  propertyId?: string;
  brief: WizardBrief;
  /** Headline of the ad text the user picked in the campaign (shown on the image). */
  headline: string;
  /** e.g. "Ad text A", to say where the headline came from. */
  copyName?: string;
  /** The user's own text changes, saved with the draft. */
  edits?: AdTextEdits;
  onEditsChange: (edits: AdTextEdits | undefined) => void;
  /** Preview of the ad image already attached to this campaign (e.g. after reopening a draft). */
  attachedUrl?: string;
  onUploaded: (m: CreativeMedia, url: string) => void;
  onBusyChange?: (label: string | null) => void;
};

const LAYOUT_NAMES: Record<AdDesign["layout"], string> = {
  band: "Photo + strip",
  overlay: "Full photo",
  frame: "Framed",
  split: "Side by side",
  poster: "Poster",
};


const same = (a: AdDesign, b: AdDesign) => a.layout === b.layout && a.palette === b.palette;

/**
 * "Make my ad image": the user adds one photo (or none), picks from designs built around it,
 * and can change any line of text on it. The headline comes from the ad text they picked in
 * the campaign. The result is a normal 1080×1350 JPG, so launch works exactly like an upload.
 */
export function AdImageMaker({
  orgId,
  token,
  propertyId,
  brief,
  headline,
  copyName,
  edits,
  onEditsChange,
  attachedUrl,
  onUploaded,
  onBusyChange,
}: Props) {
  const inputRef = useRef<HTMLInputElement>(null);
  const bigRef = useRef<HTMLCanvasElement>(null);
  const thumbRefs = useRef<(HTMLCanvasElement | null)[]>([]);
  const [photo, setPhoto] = useState<HTMLImageElement | null>(null);
  const [photoPalette, setPhotoPalette] = useState<Palette | null>(null);
  const [photoName, setPhotoName] = useState("");
  const [useDrawing, setUseDrawing] = useState(false);
  const [round, setRound] = useState(0);
  const [design, setDesign] = useState<AdDesign | null>(null);
  const [busy, setBusy] = useState("");
  const [error, setError] = useState("");
  /** What was last saved to the campaign, to tell the user when the image has changed since. */
  const [savedKey, setSavedKey] = useState("");
  const [fontsReady, setFontsReady] = useState(false);
  const [dragging, setDragging] = useState(false);
  // Several designs → several ads; Meta shows the one people respond to most.
  const [testDesigns, setTestDesigns] = useState(true);
  // Dealer's logo, name and phone from the brand kit (Settings), on every design.
  const { kit, brand, on: brandOn, setOn: setBrandOn, has: hasBrandKit } = useAdBrand(orgId, token);

  // Canvas can't wait for web fonts by itself: load them, then redraw.
  useEffect(() => {
    let live = true;
    loadAdFonts().then(() => live && setFontsReady(true));
    return () => {
      live = false;
    };
  }, []);

  const base = useMemo(() => adTextFor(brief, brief.leadDestination, { headline }), [brief, headline]);
  const text = useMemo(() => applyTextEdits(base, edits), [base, edits]);
  // Wording Meta rejects (shown under the text editor) can't go on the image.
  const textBlocked = useMemo(() => imageTextBlocked(text), [text]);
  const ready = Boolean(photo || useDrawing);
  const designs = useMemo(
    () => suggestDesigns(`${brief.project}|${photoName || "drawing"}`, Boolean(photo), round),
    [brief.project, photoName, photo, round],
  );
  const chosen = design && designs.some((d) => same(d, design)) ? design : designs[0];
  const toSend = testDesigns ? designsToTest(chosen, designs) : [chosen];
  // Meta only takes a separate Stories picture for lead-page ads (see MetaLaunchService).
  const withStories = brief.leadDestination === "website";
  const currentKey = JSON.stringify([text, toSend, photoName, useDrawing, withStories, brand?.line ?? null, !!brand?.logo]);
  const saved = savedKey !== "" && savedKey === currentKey;

  // Thumbnails: every suggestion drawn with the real photo and text.
  useEffect(() => {
    if (!ready) return;
    designs.forEach((d, i) => {
      const c = thumbRefs.current[i];
      if (c) drawAdImage(c, photo, text, d, brief.ptype, photoPalette, FONTS, brand);
    });
  }, [ready, designs, photo, text, brief.ptype, photoPalette, fontsReady, brand]);

  useEffect(() => {
    if (ready && bigRef.current) drawAdImage(bigRef.current, photo, text, chosen, brief.ptype, photoPalette, FONTS, brand);
  }, [ready, chosen, photo, text, brief.ptype, photoPalette, fontsReady, brand]);

  function busyLabel(label: string) {
    setBusy(label);
    onBusyChange?.(label || null);
  }

  async function pickPhoto(file: File) {
    setError("");
    try {
      busyLabel("Preparing photo…");
      const n = await normalizeImageFile(file);
      const url = URL.createObjectURL(n.file);
      let img: HTMLImageElement;
      try {
        img = await loadImage(url);
      } finally {
        URL.revokeObjectURL(url);
      }
      setPhoto(img);
      setPhotoPalette(paletteFromPhoto(img));
      setPhotoName(file.name);
      setUseDrawing(false);
      setRound(0);
      setDesign(null);
    } catch (e) {
      setError(e instanceof Error ? e.message : "This photo couldn't be opened.");
    } finally {
      busyLabel("");
      if (inputRef.current) inputRef.current.value = "";
    }
  }

  async function saveImage() {
    if (!token || !ready) return;
    setError("");
    const key = currentKey;
    const list = toSend;
    try {
      const feed: { id: string; url: string; file: File; contentType?: string; fileName?: string; sizeBytes?: number }[] = [];
      const stories: string[] = [];
      for (let i = 0; i < list.length; i++) {
        const step = list.length > 1 ? ` (design ${i + 1} of ${list.length})` : "";
        busyLabel(`Making your ad image${step}…`);
        const file = await renderAdImageFile(photo, text, list[i], brief.ptype, photoPalette, FONTS, brand);
        busyLabel(`Saving${step}…`);
        const up = await uploadCreativeMedia({ orgId, token, file, fileName: file.name, kind: "image", propertyId });
        feed.push({ id: up.id, url: up.url, file, contentType: up.contentType, fileName: up.fileName, sizeBytes: up.sizeBytes });
        if (withStories) {
          // A Stories version is a bonus: if it fails, the feed picture is still used there.
          try {
            busyLabel(`Making the Stories version${step}…`);
            const story = await renderStoryImageFile(photo, text, list[i], brief.ptype, photoPalette, FONTS, brand);
            const su = await uploadCreativeMedia({ orgId, token, file: story, fileName: story.name, kind: "image", propertyId });
            stories.push(su.id);
          } catch {
            stories.push("");
          }
        }
      }
      const main = feed[0];
      onUploaded(
        {
          kind: "image",
          mediaId: main.id,
          contentType: main.contentType || "image/jpeg",
          fileName: main.fileName || main.file.name,
          sizeBytes: main.sizeBytes || main.file.size,
          width: AD_WIDTH,
          height: AD_HEIGHT,
          ...(feed.length > 1 ? { alternateIds: feed.slice(1).map((x) => x.id) } : {}),
          ...(stories.some(Boolean) ? { storyIds: stories } : {}),
        },
        main.url,
      );
      setSavedKey(key);
    } catch (e) {
      setError(e instanceof ApiError ? e.message : e instanceof Error ? e.message : "Couldn't save the image.");
    } finally {
      busyLabel("");
    }
  }

  async function download() {
    if (!ready) return;
    const file = await renderAdImageFile(photo, text, chosen, brief.ptype, photoPalette, FONTS, brand);
    const url = URL.createObjectURL(file);
    const a = document.createElement("a");
    a.href = url;
    a.download = file.name;
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }

  return (
    <div className="space-y-4 rounded-2xl border border-ink/15 bg-white p-4 md:p-5">
      <div>
        <p className="text-lg font-semibold">Your ad image</p>
        <p className="text-sm text-ink-mute">
          Upload one project photo. We turn it into a ready Facebook and Instagram ad with your project name, price,
          location and ad text. Pick a design and change any line.
        </p>
      </div>

      <input
        ref={inputRef}
        type="file"
        className="sr-only"
        accept="image/*,.jpg,.jpeg,.png,.webp,.heic,.heif"
        aria-label="Choose a project photo"
        onChange={(e) => {
          const f = e.target.files?.[0];
          if (f) void pickPhoto(f);
        }}
      />

      {!ready && attachedUrl ? (
        <div className="flex items-center gap-4 rounded-2xl border border-ink/15 bg-mist/40 p-3">
          {/* eslint-disable-next-line @next/next/no-img-element -- signed, short-lived storage URL */}
          <img src={attachedUrl} alt="" className="h-24 w-[77px] rounded-lg object-cover" />
          <p className="text-sm">
            <span className="font-semibold text-signal-dim">✓ Your ad image is attached to this campaign.</span>
            <br />
            <span className="text-ink-mute">To change it, upload the project photo again below.</span>
          </p>
        </div>
      ) : null}

      {!photo ? (
        <div
          onDragOver={(e) => {
            e.preventDefault();
            setDragging(true);
          }}
          onDragLeave={() => setDragging(false)}
          onDrop={(e) => {
            e.preventDefault();
            setDragging(false);
            const f = e.dataTransfer.files?.[0];
            if (f) void pickPhoto(f);
          }}
          className={clsx(
            "flex flex-col items-center gap-2 rounded-2xl border-2 border-dashed p-6 text-center transition",
            dragging ? "border-signal bg-signal/10" : "border-signal-dim/40 bg-mist/40",
          )}
        >
          <p className="text-lg font-semibold">{busy || "Upload your project photo"}</p>
          <p className="text-sm text-ink-mute">
            Building, sample flat, site or plot photo from your phone. We design the ad around it.
          </p>
          <button type="button" className="btn-primary mt-1" disabled={Boolean(busy)} onClick={() => inputRef.current?.click()}>
            Choose photo
          </button>
        </div>
      ) : null}

      <div className="flex flex-wrap items-center gap-2">
        {photo ? (
          <button type="button" className="btn-ghost" disabled={Boolean(busy)} onClick={() => inputRef.current?.click()}>
            Change photo
          </button>
        ) : null}
        {!photo ? (
          <button
            type="button"
            className={clsx("btn-ghost", useDrawing && "border-signal-dim text-signal-dim")}
            disabled={Boolean(busy)}
            onClick={() => setUseDrawing(true)}
          >
            No photo yet? Use a drawing for now
          </button>
        ) : (
          <span className="truncate text-sm text-ink-mute">{photoName}</span>
        )}
      </div>

      {photo ? (
        <p className="text-xs text-ink-mute">
          Use a photo of your own project, or one you have permission to use. Don&apos;t use other builders&apos;
          photos or downloaded templates.
        </p>
      ) : null}
      {useDrawing && !photo ? (
        <p className="text-sm text-ink-mute">
          The drawing is marked &ldquo;Illustration for reference&rdquo;. A real photo of the site usually gets more
          leads.
        </p>
      ) : null}

      {ready ? (
        <>
          <div>
            <div className="mb-2 flex items-center justify-between gap-2">
              <p className="text-sm font-semibold">Pick a design</p>
              <button
                type="button"
                className="text-sm font-semibold text-signal-dim hover:underline"
                onClick={() => {
                  setRound((r) => r + 1);
                  setDesign(null);
                }}
              >
                ↻ More designs
              </button>
            </div>
            <div className="grid grid-cols-3 gap-2" role="radiogroup" aria-label="Ad designs">
              {designs.map((d, i) => {
                const on = same(d, chosen);
                return (
                  <button
                    key={`${round}-${d.layout}-${d.palette}`}
                    type="button"
                    role="radio"
                    aria-checked={on}
                    aria-label={`${LAYOUT_NAMES[d.layout]}${d.palette === "photo" ? ", colours from your photo" : ""}`}
                    onClick={() => setDesign(d)}
                    className={clsx(
                      "relative overflow-hidden rounded-lg border-2 text-left transition",
                      on
                        ? "border-signal-dim shadow-lg ring-4 ring-signal/40"
                        : "border-transparent opacity-80 hover:border-signal/50 hover:opacity-100",
                    )}
                  >
                    {on ? (
                      <span className="absolute right-1.5 top-1.5 rounded-full bg-signal-dim px-2 py-0.5 text-[11px] font-bold text-white shadow">
                        ✓ Selected
                      </span>
                    ) : null}
                    <canvas
                      ref={(el) => {
                        thumbRefs.current[i] = el;
                      }}
                      width={AD_WIDTH}
                      height={AD_HEIGHT}
                      className="block w-full"
                    />
                    <span className="block truncate bg-mist/60 px-1.5 py-1 text-[11px] font-semibold">
                      {LAYOUT_NAMES[d.layout]}
                      {d.palette === "photo" ? " · photo colours" : ""}
                    </span>
                  </button>
                );
              })}
            </div>
          </div>

          <div className="grid gap-4 md:grid-cols-[minmax(0,1fr)_minmax(0,1fr)]">
            <canvas
              ref={bigRef}
              width={AD_WIDTH}
              height={AD_HEIGHT}
              className="w-full max-w-[360px] rounded-xl border border-ink/10"
              aria-label="Chosen ad image"
            />

            <AdTextEditor base={base} edits={edits} onEditsChange={onEditsChange} copyName={copyName} />
          </div>

          <BrandStrip
            orgId={orgId}
            has={hasBrandKit}
            on={brandOn}
            onChange={setBrandOn}
            line={brand?.line || ""}
            logoData={kit?.logoData || ""}
          />

          {savedKey && !saved ? (
            <p className="rounded-xl bg-amber-50 px-3 py-2 text-sm text-amber-900">
              You changed the image. Press <b>Use this image</b> again to update the ad.
            </p>
          ) : null}

          <label className="flex items-start gap-2 rounded-xl bg-signal/5 px-3 py-2 text-sm">
            <input
              type="checkbox"
              className="mt-1"
              checked={testDesigns}
              onChange={(e) => setTestDesigns(e.target.checked)}
            />
            <span>
              <b>Let Meta test {designsToTest(chosen, designs).length} designs (recommended)</b>
              <span className="block text-ink-mute">
                {testDesigns
                  ? `We send your design plus ${toSend.length - 1} more with the same text. Meta shows the one that gets the most leads, at no extra cost.`
                  : "Only the design above is sent."}
                {withStories ? " Each one also gets a tall Stories version, made for you." : ""}
              </span>
            </span>
          </label>
          {testDesigns && toSend.length > 1 ? (
            <div className="flex gap-2" aria-label="Designs Meta will test">
              {toSend.map((d, i) => (
                <span key={i} className="rounded-full border border-ink/15 px-2.5 py-0.5 text-xs font-semibold text-ink-mute">
                  {i === 0 ? "Yours" : `Design ${i + 1}`}: {d.layout}
                </span>
              ))}
            </div>
          ) : null}

          <div className="flex flex-wrap gap-2">
            <button type="button" className="btn-primary" disabled={!token || Boolean(busy) || textBlocked} onClick={() => void saveImage()}>
              {busy || (textBlocked ? "Change the text marked 'Must change'" : saved ? "✓ Used in this campaign" : "Use this image")}
            </button>
            <button type="button" className="btn-ghost" disabled={Boolean(busy)} onClick={() => void download()}>
              Download
            </button>
          </div>
        </>
      ) : null}

      {error ? (
        <p role="alert" className="rounded-xl bg-danger/10 px-3 py-2 text-sm font-semibold text-danger">
          {error}
        </p>
      ) : null}
    </div>
  );
}
