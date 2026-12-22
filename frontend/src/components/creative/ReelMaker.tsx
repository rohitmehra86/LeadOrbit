"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import clsx from "clsx";
import { ApiError } from "@/lib/api";
import type { WizardBrief } from "@/lib/campaignWizard";
import { type CreativeMedia, uploadCreativeMedia, uploadCreativeMediaDirect } from "@/lib/creativeMedia";
import {
  type AdTextEdits,
  type Palette,
  type PaletteId,
  PALETTES,
  REEL_END_MIN_CLIP,
  REEL_END_SEC,
  adTextFor,
  applyTextEdits,
  drawReelFrame,
  reelFrameFit,
  paletteFromPhoto,
  paletteOf,
} from "@/lib/adImage";
import { imageTextBlocked } from "@/lib/adRules";
import { BrandStrip, useAdBrand } from "./BrandStrip";
import {
  REEL_DEFAULT_SEC,
  REEL_HEIGHT,
  REEL_LENGTHS,
  REEL_WIDTH,
  type ReelSourceInfo,
  ReelError,
  canMakeReels,
  makeReel,
  planTrim,
  probeReelSource,
} from "@/lib/reelMaker";
import { AdTextEditor } from "@/components/creative/AdTextEditor";
import { AD_FONTS, loadAdFonts } from "@/components/creative/adFonts";

type Props = {
  orgId: string;
  token: string | null;
  propertyId?: string;
  brief: WizardBrief;
  headline: string;
  copyName?: string;
  /** Same text changes as the photo maker (one set per campaign). */
  edits?: AdTextEdits;
  onEditsChange: (edits: AdTextEdits | undefined) => void;
  /** The Reel already attached to this campaign (e.g. after reopening a draft). */
  attachedUrl?: string;
  attachedPoster?: string;
  onUploaded: (m: CreativeMedia, url: string, posterUrl?: string) => void;
  onBusyChange?: (label: string | null) => void;
};

const COLOURS: { id: PaletteId; name: string }[] = [
  { id: "photo", name: "From your video" },
  { id: "navy", name: "Navy & gold" },
  { id: "emerald", name: "Green & gold" },
  { id: "maroon", name: "Maroon" },
  { id: "sunny", name: "Yellow" },
  { id: "white", name: "White" },
];

const fmt = (s: number) => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, "0")}`;

/**
 * "Upload project video": any phone video becomes a branded 1080×1920 Reel (project name,
 * price, location, RERA and a closing call-to-action card) in the browser, then uploads like a
 * normal video, so launch works the same for WhatsApp, Instant form and lead-page ads.
 */
export function ReelMaker({
  orgId,
  token,
  propertyId,
  brief,
  headline,
  copyName,
  edits,
  onEditsChange,
  attachedUrl,
  attachedPoster,
  onUploaded,
  onBusyChange,
}: Props) {
  const inputRef = useRef<HTMLInputElement>(null);
  const videoRef = useRef<HTMLVideoElement>(null);
  const canvasRef = useRef<HTMLCanvasElement>(null);
  const abortRef = useRef<AbortController | null>(null);
  const [supported, setSupported] = useState<boolean | null>(null);
  const [file, setFile] = useState<File | null>(null);
  const [info, setInfo] = useState<ReelSourceInfo | null>(null);
  const [srcUrl, setSrcUrl] = useState("");
  const [start, setStart] = useState(0);
  const [length, setLength] = useState<number>(REEL_DEFAULT_SEC);
  const [mute, setMute] = useState(false);
  const [colour, setColour] = useState<PaletteId>("photo");
  const [videoPalette, setVideoPalette] = useState<Palette | null>(null);
  const [busy, setBusy] = useState("");
  const [error, setError] = useState("");
  const [notes, setNotes] = useState<string[]>([]);
  const [savedKey, setSavedKey] = useState("");
  const [resultUrl, setResultUrl] = useState("");
  const [fontsReady, setFontsReady] = useState(false);
  const [playing, setPlaying] = useState(false);
  const [dragging, setDragging] = useState(false);

  useEffect(() => {
    let live = true;
    void canMakeReels().then((ok) => live && setSupported(ok));
    void loadAdFonts().then(() => live && setFontsReady(true));
    return () => {
      live = false;
    };
  }, []);

  // Free the object URLs when they change or the maker closes.
  useEffect(() => () => void (srcUrl && URL.revokeObjectURL(srcUrl)), [srcUrl]);
  useEffect(() => () => void (resultUrl && URL.revokeObjectURL(resultUrl)), [resultUrl]);

  const base = useMemo(() => adTextFor(brief, brief.leadDestination, { headline }), [brief, headline]);
  const text = useMemo(() => applyTextEdits(base, edits), [base, edits]);
  // Wording Meta rejects (shown under the text editor) can't go on the image.
  const textBlocked = useMemo(() => imageTextBlocked(text), [text]);
  // Dealer's logo, name and phone from the brand kit: at the top and on the end card.
  const { kit, brand, on: brandOn, setOn: setBrandOn, has: hasBrandKit } = useAdBrand(orgId, token);
  const trim = useMemo(() => planTrim(info?.durationSec || 0, start, length), [info, start, length]);
  const design = useMemo(() => ({ layout: "band" as const, palette: colour }), [colour]);
  const currentKey = JSON.stringify([file?.name, file?.size, trim, mute, colour, text, brand?.line ?? null, !!brand?.logo]);
  const saved = savedKey !== "" && savedKey === currentKey;
  const endCard = trim.length >= REEL_END_MIN_CLIP;

  function busyLabel(label: string) {
    setBusy(label);
    onBusyChange?.(label || null);
  }

  // Live preview: the real video with the same drawing the export uses.
  useEffect(() => {
    const v = videoRef.current;
    const c = canvasRef.current;
    if (!v || !c || !srcUrl) return;
    const ctx = c.getContext("2d");
    if (!ctx) return;
    let raf = 0;
    const draw = () => {
      if (v.readyState >= 2) {
        if (v.currentTime < trim.start - 0.05 || v.currentTime > trim.end) v.currentTime = trim.start;
        const tSec = Math.max(0, v.currentTime - trim.start);
        drawReelFrame(ctx, { src: v, width: v.videoWidth, height: v.videoHeight }, text, design, tSec, trim.length, videoPalette, AD_FONTS, brand);
      }
      if (!v.paused) raf = requestAnimationFrame(draw);
    };
    const kick = () => {
      cancelAnimationFrame(raf);
      raf = requestAnimationFrame(draw);
    };
    kick();
    v.addEventListener("seeked", kick);
    v.addEventListener("loadeddata", kick);
    v.addEventListener("play", kick);
    return () => {
      cancelAnimationFrame(raf);
      v.removeEventListener("seeked", kick);
      v.removeEventListener("loadeddata", kick);
      v.removeEventListener("play", kick);
    };
  }, [srcUrl, trim, text, design, videoPalette, fontsReady, brand]);

  async function pickVideo(f: File) {
    setError("");
    setNotes([]);
    try {
      busyLabel("Opening your video…");
      const i = await probeReelSource(f);
      setFile(f);
      setInfo(i);
      setStart(0);
      setLength(Math.min(REEL_DEFAULT_SEC, Math.max(1, Math.floor(i.durationSec))));
      setMute(false);
      setVideoPalette(null);
      setColour("photo");
      setSavedKey("");
      setResultUrl("");
      setPlaying(false);
      setSrcUrl(URL.createObjectURL(f));
    } catch (e) {
      setError(e instanceof Error ? e.message : "This video couldn't be opened.");
    } finally {
      busyLabel("");
      if (inputRef.current) inputRef.current.value = "";
    }
  }

  // Colours "from your video": sample a frame once it can be drawn.
  function onLoaded() {
    const v = videoRef.current;
    if (!v || videoPalette || !v.videoWidth) return;
    const c = document.createElement("canvas");
    c.width = 96;
    c.height = Math.max(1, Math.round((96 * v.videoHeight) / v.videoWidth));
    c.getContext("2d")?.drawImage(v, 0, 0, c.width, c.height);
    try {
      setVideoPalette(paletteFromPhoto(c));
    } catch {
      // Keep the default colours.
    }
  }

  function togglePlay() {
    const v = videoRef.current;
    if (!v) return;
    if (v.paused) {
      void v.play();
      setPlaying(true);
    } else {
      v.pause();
      setPlaying(false);
    }
  }

  function seek(sec: number) {
    const v = videoRef.current;
    if (v) v.currentTime = sec;
  }

  async function saveReel() {
    if (!token || !file || !info) return;
    setError("");
    setNotes([]);
    videoRef.current?.pause();
    setPlaying(false);
    const key = currentKey;
    const controller = new AbortController();
    abortRef.current = controller;
    try {
      busyLabel("Making your Reel… 0%");
      const reel = await makeReel(file, {
        start: trim.start,
        end: trim.end,
        mute,
        signal: controller.signal,
        fileName: brief.project || file.name,
        onProgress: (p) => busyLabel(`Making your Reel… ${Math.round(p * 100)}%`),
        draw: (ctx, frame, tSec, total) => drawReelFrame(ctx, frame, text, design, tSec, total, videoPalette, AD_FONTS, brand),
      });
      const up = await uploadCreativeMediaDirect({
        orgId,
        token,
        file: reel.file,
        fileName: reel.file.name,
        kind: "video",
        propertyId,
        signal: controller.signal,
        onProgress: (f) => busyLabel(`Uploading… ${Math.round(f * 100)}%`),
      });
      let thumbnailId: string | undefined;
      let posterUrl: string | undefined;
      if (reel.cover) {
        busyLabel("Saving the cover…");
        try {
          const t = await uploadCreativeMedia({
            orgId,
            token,
            file: reel.cover,
            fileName: "reel-cover.jpg",
            kind: "thumbnail",
            propertyId,
            signal: controller.signal,
          });
          thumbnailId = t.id;
          posterUrl = t.url;
        } catch {
          // Non-fatal: Meta makes its own cover.
        }
      }
      onUploaded(
        {
          kind: "video",
          mediaId: up.id,
          contentType: up.contentType || "video/mp4",
          fileName: up.fileName || reel.file.name,
          sizeBytes: up.sizeBytes || reel.file.size,
          width: REEL_WIDTH,
          height: REEL_HEIGHT,
          durationSec: reel.durationSec,
          thumbnailId,
        },
        up.url,
        posterUrl,
      );
      setResultUrl(URL.createObjectURL(reel.file));
      setNotes(reel.notes);
      setSavedKey(key);
    } catch (e) {
      if (controller.signal.aborted) setError("Stopped. Nothing was saved.");
      else if (e instanceof ReelError || e instanceof ApiError || e instanceof Error) setError(e.message);
      else setError("Couldn't make the Reel.");
    } finally {
      abortRef.current = null;
      busyLabel("");
    }
  }

  async function download() {
    if (!resultUrl) return;
    const a = document.createElement("a");
    a.href = resultUrl;
    a.download = `${(brief.project || "project").replace(/[^a-zA-Z0-9]+/g, "-")}-reel.mp4`;
    a.click();
  }

  const lengths = info
    ? [...REEL_LENGTHS.filter((l) => l < info.durationSec), ...(info.durationSec <= 60 ? [Math.floor(info.durationSec)] : [])]
    : [];
  const frameFit = info ? reelFrameFit(info.width, info.height) : "cover";

  return (
    <div className="space-y-4 rounded-2xl border border-ink/15 bg-white p-4 md:p-5">
      <div>
        <p className="text-lg font-semibold">Your Reel</p>
        <p className="text-sm text-ink-mute">
          Upload a walkthrough or site video from your phone. We make a full-screen Reel for Facebook and Instagram with
          your project name, price, location and a closing &ldquo;{text.cta || "contact us"}&rdquo; card.
        </p>
      </div>

      <input
        ref={inputRef}
        type="file"
        className="sr-only"
        accept="video/*,.mp4,.mov,.m4v,.webm"
        aria-label="Choose a project video"
        onChange={(e) => {
          const f = e.target.files?.[0];
          if (f) void pickVideo(f);
        }}
      />

      {supported === false ? (
        <p role="alert" className="rounded-xl bg-amber-50 px-3 py-2 text-sm text-amber-900">
          This browser can&apos;t make Reels. Open LeadOrbit in <b>Chrome or Edge</b> on a computer, or choose{" "}
          <b>Option 2</b> to upload a finished video.
        </p>
      ) : null}

      {!file && attachedUrl ? (
        <div className="flex items-center gap-4 rounded-2xl border border-ink/15 bg-mist/40 p-3">
          <video src={attachedUrl} poster={attachedPoster} className="h-32 w-[72px] rounded-lg bg-black object-cover" muted playsInline />
          <p className="text-sm">
            <span className="font-semibold text-signal-dim">✓ Your Reel is attached to this campaign.</span>
            <br />
            <span className="text-ink-mute">To change it, upload the project video again below.</span>
          </p>
        </div>
      ) : null}

      {!file ? (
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
            if (f) void pickVideo(f);
          }}
          className={clsx(
            "flex flex-col items-center gap-2 rounded-2xl border-2 border-dashed p-6 text-center transition",
            dragging ? "border-signal bg-signal/10" : "border-signal-dim/40 bg-mist/40",
          )}
        >
          <p className="text-lg font-semibold">{busy || "Upload your project video"}</p>
          <p className="text-sm text-ink-mute">
            Any video from your phone: upright or sideways, any length. Walk through the flat, the building, the
            amenities.
          </p>
          <button
            type="button"
            className="btn-primary mt-1"
            disabled={Boolean(busy) || supported === false}
            onClick={() => inputRef.current?.click()}
          >
            Choose video
          </button>
        </div>
      ) : null}

      {file && info ? (
        <>
          <div className="flex flex-wrap items-center gap-2">
            <button type="button" className="btn-ghost" disabled={Boolean(busy)} onClick={() => inputRef.current?.click()}>
              Change video
            </button>
            <span className="truncate text-sm text-ink-mute">
              {file.name} · {fmt(info.durationSec)}
              {frameFit === "blur" ? " · sideways, shown whole on a soft background" : ""}
              {frameFit === "contain" ? " · shown whole" : ""}
            </span>
          </div>

          <div className="grid gap-4 md:grid-cols-[minmax(0,300px)_minmax(0,1fr)]">
            <div className="space-y-2">
              <canvas
                ref={canvasRef}
                width={REEL_WIDTH}
                height={REEL_HEIGHT}
                className="w-full max-w-[300px] rounded-xl border border-ink/10 bg-black"
                aria-label="Reel preview"
              />
              {/* Source for the preview; hidden, the canvas shows it with the text. */}
              <video
                ref={videoRef}
                src={srcUrl}
                className="hidden"
                muted={mute}
                playsInline
                preload="auto"
                onLoadedData={onLoaded}
                onPause={() => setPlaying(false)}
              />
              <div className="flex flex-wrap gap-2">
                <button type="button" className="btn-ghost" disabled={Boolean(busy)} onClick={togglePlay}>
                  {playing ? "❚❚ Pause" : "▶ Play"}
                </button>
                {endCard ? (
                  <button
                    type="button"
                    className="btn-ghost"
                    disabled={Boolean(busy)}
                    onClick={() => seek(trim.end - REEL_END_SEC + 0.6)}
                  >
                    See the end card
                  </button>
                ) : null}
              </div>
            </div>

            <div className="min-w-0 space-y-4">
              <div>
                <p className="text-sm font-semibold">Length</p>
                <div className="mt-1 flex flex-wrap gap-2" role="radiogroup" aria-label="Reel length">
                  {lengths.map((l) => (
                    <button
                      key={l}
                      type="button"
                      role="radio"
                      aria-checked={trim.length === l}
                      onClick={() => setLength(l)}
                      className={clsx(
                        "rounded-full border px-3 py-1 text-sm font-semibold",
                        trim.length === l ? "border-signal-dim bg-signal/10 text-signal-dim" : "border-ink/15",
                      )}
                    >
                      {l} sec{l === Math.floor(info.durationSec) && l > 0 ? " (whole video)" : ""}
                    </button>
                  ))}
                </div>
                <p className="mt-1 text-xs text-ink-mute">15–30 seconds gets the most views. Meta allows up to 60 here.</p>
              </div>

              {info.durationSec > trim.length + 0.5 ? (
                <label className="block">
                  <span className="text-sm font-semibold">
                    Start at {fmt(trim.start)} <span className="font-normal text-ink-mute">(ends {fmt(trim.end)})</span>
                  </span>
                  <input
                    type="range"
                    className="mt-1 w-full"
                    min={0}
                    max={Math.max(0, info.durationSec - trim.length)}
                    step={0.5}
                    value={trim.start}
                    onChange={(e) => {
                      setStart(Number(e.target.value));
                      seek(Number(e.target.value));
                    }}
                  />
                </label>
              ) : null}

              {info.hasSound ? (
                <label className="flex items-start gap-2 text-sm">
                  <input type="checkbox" className="mt-0.5 h-4 w-4" checked={mute} onChange={(e) => setMute(e.target.checked)} />
                  <span>
                    Remove the original sound{" "}
                    <span className="text-ink-mute">
                      — do this if the video has film songs or other music. Meta doesn&apos;t allow licensed music in
                      Reels ads.
                    </span>
                  </span>
                </label>
              ) : null}

              <div>
                <p className="text-sm font-semibold">Colours</p>
                <div className="mt-1 flex flex-wrap gap-2" role="radiogroup" aria-label="Reel colours">
                  {COLOURS.map((c) => {
                    const p = paletteOf(c.id, videoPalette);
                    return (
                      <button
                        key={c.id}
                        type="button"
                        role="radio"
                        aria-checked={colour === c.id}
                        onClick={() => setColour(c.id)}
                        className={clsx(
                          "flex items-center gap-1.5 rounded-full border px-2.5 py-1 text-xs font-semibold",
                          colour === c.id ? "border-signal-dim bg-signal/10" : "border-ink/15",
                        )}
                      >
                        <span className="h-3.5 w-3.5 rounded-full" style={{ background: c.id === "white" ? PALETTES.white.accent : p.band }} />
                        <span className="h-3.5 w-3.5 rounded-full" style={{ background: p.accent }} />
                        {c.name}
                      </button>
                    );
                  })}
                </div>
              </div>
            </div>
          </div>

          <BrandStrip
            orgId={orgId}
            has={hasBrandKit}
            on={brandOn}
            onChange={setBrandOn}
            line={brand?.line || ""}
            logoData={kit?.logoData || ""}
          />

          <AdTextEditor
            base={base}
            edits={edits}
            onEditsChange={onEditsChange}
            copyName={copyName}
            title="Text on the video"
            hint="Change any line. Clear a box to remove that line from the Reel."
          />

          <p className="text-xs text-ink-mute">
            Use a video of your own project, or one you have permission to use. Don&apos;t use other builders&apos;
            videos or downloaded clips.
          </p>

          {savedKey && !saved ? (
            <p className="rounded-xl bg-amber-50 px-3 py-2 text-sm text-amber-900">
              You changed the Reel. Press <b>Make my Reel</b> again to update the ad.
            </p>
          ) : null}
          {notes.map((n) => (
            <p key={n} className="rounded-xl bg-amber-50 px-3 py-2 text-sm text-amber-900">
              {n}
            </p>
          ))}

          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              className="btn-primary"
              disabled={!token || Boolean(busy) || textBlocked || supported === false}
              onClick={() => void saveReel()}
            >
              {busy || (textBlocked ? "Change the text marked 'Must change'" : saved ? "✓ Used in this campaign" : "Make my Reel")}
            </button>
            {busy && abortRef.current ? (
              <button type="button" className="btn-ghost" onClick={() => abortRef.current?.abort()}>
                Stop
              </button>
            ) : null}
            {saved && resultUrl ? (
              <button type="button" className="btn-ghost" onClick={() => void download()}>
                Download
              </button>
            ) : null}
          </div>
          {busy.startsWith("Making") ? (
            <p className="text-xs text-ink-mute">
              Takes about as long as the video on a computer. Keep this tab open.
            </p>
          ) : null}
          {saved && resultUrl ? (
            <div className="flex items-start gap-3 rounded-2xl border border-signal-dim/30 bg-signal/5 p-3">
              <video src={resultUrl} className="h-48 w-[108px] rounded-lg bg-black object-contain" controls playsInline />
              <p className="text-sm">
                <span className="font-semibold text-signal-dim">✓ Your Reel is ready and attached to this campaign.</span>
                <br />
                <span className="text-ink-mute">
                  1080×1920, {Math.round(trim.length)} seconds{mute || !info.hasSound ? ", no sound" : ""}. Play it here
                  to check it.
                </span>
              </p>
            </div>
          ) : null}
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
