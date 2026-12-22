/**
 * Photo clean-up and "Make my ad image" for non-technical users.
 *
 * 1. Auto-fix: any photo the browser can open (WebP, HEIC on iPhone Safari, GIF, BMP, huge PNGs)
 *    becomes a Meta-ready JPG, with no questions asked.
 * 2. Ad image: the user's photo plus the project details they already typed, laid out as a
 *    1080×1350 (4:5) feed ad. No design work, and little room for Meta rule problems.
 *
 * The planning and text helpers are pure (tested); drawing needs a browser canvas.
 */
import { describeProperty, money, type LeadDestination, type WizardBrief } from "@/lib/campaignWizard";
import { IMAGE_MAX_BYTES, IMAGE_TYPES } from "@/lib/creativeMedia";

// ---------------------------------------------------------------- 1. auto-fix uploads

/** Largest side we keep. Meta shows ads at most ~1440 px wide; 2560 leaves room for crops. */
export const MAX_SIDE = 2560;
/** Files above this are re-encoded even when JPG/PNG, so uploads stay quick on mobile data. */
export const REENCODE_ABOVE_BYTES = 8 * 1024 * 1024;
/** Meta's widest (1.91:1) and tallest (9:16) image shapes. */
export const WIDEST = 1.91;
export const TALLEST = 9 / 16;

export type NormalizePlan = {
  /** True when the browser must redraw the photo as a JPG. */
  reencode: boolean;
  /** Output size (equals the input when only the format changes). */
  width: number;
  height: number;
  /** Canvas size: larger than the photo when blurred side bars are added. */
  canvasWidth: number;
  canvasHeight: number;
  /** Plain-language notes for the user, e.g. "Converted your WebP photo to JPG." */
  notes: string[];
};

function formatName(type: string, name: string): string {
  const ext = name.toLowerCase().split(".").pop() || "";
  if (type.includes("heic") || type.includes("heif") || ext === "heic" || ext === "heif") return "iPhone (HEIC)";
  if (type.includes("webp") || ext === "webp") return "WebP";
  if (type.includes("gif") || ext === "gif") return "GIF";
  if (type.includes("bmp") || ext === "bmp") return "BMP";
  if (type.includes("avif") || ext === "avif") return "AVIF";
  if (type.includes("tif") || ext === "tif" || ext === "tiff") return "TIFF";
  if (type.includes("png") || ext === "png") return "PNG";
  return "this";
}

/** Decides what to do with a photo once its pixel size is known. */
export function planNormalize(
  file: { type: string; name: string; size: number },
  width: number,
  height: number,
): NormalizePlan {
  const type = (file.type || "").toLowerCase();
  const notes: string[] = [];
  const okType = IMAGE_TYPES.includes(type);
  let reencode = !okType || file.size > REENCODE_ABOVE_BYTES;
  if (!okType) notes.push(`Converted your ${formatName(type, file.name)} photo to JPG.`);
  else if (file.size > REENCODE_ABOVE_BYTES) notes.push("Made the file smaller so it uploads faster.");

  const scale = Math.min(1, MAX_SIDE / Math.max(width, height));
  if (scale < 1) {
    reencode = true;
    if (!notes.length) notes.push("Resized the photo to a sharp, Meta-friendly size.");
  }
  const w = Math.round(width * scale);
  const h = Math.round(height * scale);

  // Panoramas and very tall screenshots get blurred side bars instead of Meta's hard crop.
  let cw = w;
  let ch = h;
  const ratio = w / h;
  if (ratio > WIDEST * 1.05) {
    ch = Math.round(w / WIDEST);
    notes.push("Your photo is very wide, so we added soft edges to keep all of it in the ad.");
  } else if (ratio < TALLEST * 0.95) {
    cw = Math.round(h * TALLEST);
    notes.push("Your photo is very tall, so we added soft edges to keep all of it in the ad.");
  }
  if (cw !== w || ch !== h) reencode = true;
  return { reencode, width: w, height: h, canvasWidth: cw, canvasHeight: ch, notes };
}

/** Message when the browser can't open the photo (usually iPhone HEIC on Chrome/Windows). */
export function unreadableMessage(file: { type: string; name: string }): string {
  if (formatName((file.type || "").toLowerCase(), file.name) === "iPhone (HEIC)") {
    return "This iPhone photo (HEIC) can't be opened on this computer. Send it to yourself on WhatsApp, save it from there, and upload that copy. Or take a screenshot of it.";
  }
  return "This photo couldn't be opened. Send it to yourself on WhatsApp, save it from there, and upload that copy.";
}

export async function loadImage(src: Blob | string): Promise<HTMLImageElement> {
  const url = typeof src === "string" ? src : URL.createObjectURL(src);
  try {
    const img = new Image();
    img.decoding = "async";
    if (typeof src === "string") img.crossOrigin = "anonymous";
    await new Promise<void>((resolve, reject) => {
      img.onload = () => resolve();
      img.onerror = () => reject(new Error("unreadable"));
      img.src = url;
    });
    return img;
  } finally {
    if (typeof src !== "string") setTimeout(() => URL.revokeObjectURL(url), 0);
  }
}

function canvasToJpeg(canvas: HTMLCanvasElement, quality: number): Promise<Blob> {
  return new Promise((resolve, reject) =>
    canvas.toBlob((b) => (b ? resolve(b) : reject(new Error("encode"))), "image/jpeg", quality),
  );
}

/** Draws `img` to cover the w×h box (CSS object-fit: cover). */
function drawCover(
  ctx: CanvasRenderingContext2D,
  img: CanvasImageSource & { width: number; height: number },
  x: number,
  y: number,
  w: number,
  h: number,
) {
  const s = Math.max(w / img.width, h / img.height);
  const sw = w / s;
  const sh = h / s;
  ctx.drawImage(img, (img.width - sw) / 2, (img.height - sh) / 2, sw, sh, x, y, w, h);
}

/**
 * Returns a Meta-ready file: the original when nothing needs fixing, else a new JPG.
 * Throws an Error with a plain-language message when the photo can't be opened.
 */
export async function normalizeImageFile(
  file: File,
): Promise<{ file: File; width: number; height: number; notes: string[] }> {
  let img: HTMLImageElement;
  try {
    img = await loadImage(file);
  } catch {
    throw new Error(unreadableMessage(file));
  }
  const plan = planNormalize(file, img.naturalWidth, img.naturalHeight);
  if (!plan.reencode) return { file, width: img.naturalWidth, height: img.naturalHeight, notes: [] };

  const canvas = document.createElement("canvas");
  canvas.width = plan.canvasWidth;
  canvas.height = plan.canvasHeight;
  const ctx = canvas.getContext("2d");
  if (!ctx) throw new Error("This browser couldn't prepare the photo. Try another browser.");
  ctx.fillStyle = "#ffffff"; // transparent PNGs get white, not black
  ctx.fillRect(0, 0, canvas.width, canvas.height);
  if (plan.canvasWidth !== plan.width || plan.canvasHeight !== plan.height) {
    ctx.filter = "blur(40px) brightness(0.85)";
    drawCover(ctx, img, -60, -60, canvas.width + 120, canvas.height + 120);
    ctx.filter = "none";
  }
  ctx.drawImage(
    img,
    (plan.canvasWidth - plan.width) / 2,
    (plan.canvasHeight - plan.height) / 2,
    plan.width,
    plan.height,
  );
  let blob = await canvasToJpeg(canvas, 0.9);
  if (blob.size > IMAGE_MAX_BYTES) blob = await canvasToJpeg(canvas, 0.75);
  const base = file.name.replace(/\.[^.]+$/, "") || "photo";
  return {
    file: new File([blob], `${base}.jpg`, { type: "image/jpeg" }),
    width: plan.canvasWidth,
    height: plan.canvasHeight,
    notes: plan.notes,
  };
}

// ---------------------------------------------------------------- 2. ad image

export const AD_WIDTH = 1080;
export const AD_HEIGHT = 1350;
/** Stories / Reels image (9:16). */
export const STORY_HEIGHT = 1920;
/** Instagram / Facebook cover the top ~13% (profile) and bottom ~18% (reply bar, button) of Stories. */
export const STORY_SAFE_TOP = 250;
export const STORY_SAFE_BOTTOM = 340;

/**
 * Layouts differ in structure, not just colour, so two campaigns rarely look alike:
 * band (photo + colour strip), overlay (full photo, text on a shade), frame (photo inside a
 * border), split (photo beside a text column), poster (photo over a curved panel).
 */
export type AdLayout = "band" | "overlay" | "frame" | "split" | "poster";
export const AD_LAYOUTS: AdLayout[] = ["band", "overlay", "frame", "split", "poster"];
/** "photo" = colours picked from the user's own photo. */
export type PaletteId = "photo" | "navy" | "sunny" | "white" | "emerald" | "maroon";
export type AdDesign = { layout: AdLayout; palette: PaletteId };

export type AdText = {
  /** The headline of the ad text the user picked (A/B/C) in the campaign, or their own. */
  headline: string;
  /** "2 & 3 BHK Flats", "150 & 200 gaj Plots" */
  unit: string;
  project: string;
  /** "by Miro Developer", or "" */
  developer: string;
  /** "From ₹45 lakh", "From ₹30,000 per gaj", or "" */
  price: string;
  /** City / area, or "" */
  location: string;
  /** Button-like line matching where leads go. */
  cta: string;
  /** "RERA: PBRERA-…", or "" */
  rera: string;
  /** The dealer's own offer line, or "" */
  offer: string;
  /** Up to 3 features the dealer ticked in step 1. */
  highlights: string[];
};

/** Longest line we allow per field on the image (the drawing also shrinks text to fit). */
export const HEADLINE_MAX = 60;
export const TEXT_FIELDS: { key: Exclude<keyof AdText, "highlights">; label: string; max: number }[] = [
  { key: "headline", label: "Headline (your ad text)", max: HEADLINE_MAX },
  { key: "unit", label: "Property type", max: 30 },
  { key: "project", label: "Project name", max: 26 },
  { key: "developer", label: "Builder", max: 34 },
  { key: "price", label: "Price", max: 30 },
  { key: "location", label: "Location", max: 28 },
  { key: "offer", label: "Offer", max: 34 },
  { key: "cta", label: "Button text", max: 40 },
  { key: "rera", label: "RERA", max: 48 },
];
export const HIGHLIGHTS_MAX = 3;
export const HIGHLIGHT_LEN = 22;

/**
 * The user's own changes to the image text. A missing key keeps the campaign text; an empty
 * string hides that line. Features are a list (up to 3).
 */
export type AdTextEdits = Partial<Record<Exclude<keyof AdText, "highlights">, string>> & { highlights?: string[] };

/** Applies the user's edits on top of the campaign text. */
export function applyTextEdits(base: AdText, edits?: AdTextEdits | null): AdText {
  if (!edits) return base;
  const out: AdText = { ...base };
  for (const { key, max } of TEXT_FIELDS) {
    const v = edits[key];
    if (typeof v === "string") out[key] = clip(v, max);
  }
  if (Array.isArray(edits.highlights)) {
    out.highlights = edits.highlights
      .map((h) => clip(String(h), HIGHLIGHT_LEN))
      .filter(Boolean)
      .slice(0, HIGHLIGHTS_MAX);
  }
  return out;
}

/** Restores edits saved in a draft, dropping anything unexpected. */
export function parseTextEdits(raw: unknown): AdTextEdits | undefined {
  if (!raw || typeof raw !== "object") return undefined;
  const r = raw as Record<string, unknown>;
  const out: AdTextEdits = {};
  for (const { key, max } of TEXT_FIELDS) {
    if (typeof r[key] === "string") out[key] = String(r[key]).slice(0, max * 2);
  }
  if (Array.isArray(r.highlights)) {
    out.highlights = r.highlights.filter((h): h is string => typeof h === "string").slice(0, HIGHLIGHTS_MAX);
  }
  return Object.keys(out).length ? out : undefined;
}

function clip(s: string, max: number): string {
  const t = s.replace(/\s+/g, " ").trim();
  return t.length > max ? `${t.slice(0, max - 1).trimEnd()}…` : t;
}

/** Text for the ad image, only from what the user entered (nothing invented). */
export function adTextFor(
  b: WizardBrief,
  destination: LeadDestination = b.leadDestination,
  copy: { headline?: string } = {},
): AdText {
  const d = describeProperty(b);
  let price = "";
  if (b.ptype === "Plot" || b.ptype === "Commercial") {
    price = d.priceHeadline.split(" · ")[0];
    if (/₹0\b/.test(price)) price = "";
  } else if (d.fromLakh > 0) {
    price = `From ${money(d.fromLakh)}`;
  }
  const location = clip(b.city || (b.landmarks || "").split(",")[0] || "", 28);
  const cta =
    destination === "whatsapp"
      ? "Chat on WhatsApp for price & brochure"
      : destination === "instant_form"
        ? "Tap Sign up to get the details"
        : "Book your site visit today";
  return {
    headline: clip(copy.headline || "", HEADLINE_MAX),
    unit: clip(d.unit.trim(), 30),
    project: clip(b.project || "", 26),
    developer: b.developer?.trim() ? clip(`by ${b.developer.trim()}`, 34) : "",
    price,
    location,
    cta,
    rera: b.rera?.trim() ? clip(`RERA: ${b.rera.trim()}`, 48) : "",
    offer: clip(b.offer || "", 34),
    highlights: (b.feats || []).filter(Boolean).slice(0, 3).map((f) => clip(f, 22)),
  };
}

// ---- colours

export type Palette = {
  bg: string;
  band: string;
  accent: string;
  accentText: string;
  title: string;
  body: string;
  muted: string;
};

export const PALETTES: Record<Exclude<PaletteId, "photo">, Palette> = {
  navy: { bg: "#0b1636", band: "#14261f", accent: "#d8b25a", accentText: "#0b1636", title: "#f3d48a", body: "#ffffff", muted: "#c9d2cc" },
  sunny: { bg: "#0d4f9c", band: "#ffcc1f", accent: "#0d4f9c", accentText: "#ffffff", title: "#0d2c54", body: "#0d2c54", muted: "#5a4a00" },
  white: { bg: "#f4f6f8", band: "#ffffff", accent: "#e23b3b", accentText: "#ffffff", title: "#111827", body: "#1f2937", muted: "#6b7280" },
  emerald: { bg: "#06352b", band: "#0b4a3b", accent: "#f5c451", accentText: "#06352b", title: "#ffe39a", body: "#ffffff", muted: "#b7d3c8" },
  maroon: { bg: "#3a0d16", band: "#5a1422", accent: "#f2c46d", accentText: "#3a0d16", title: "#ffd98f", body: "#ffffff", muted: "#e2c2c8" },
};

function hex(r: number, g: number, b: number): string {
  return `#${[r, g, b].map((v) => Math.max(0, Math.min(255, Math.round(v))).toString(16).padStart(2, "0")).join("")}`;
}

function hslToHex(h: number, s: number, l: number): string {
  const k = (n: number) => (n + h / 30) % 12;
  const a = s * Math.min(l, 1 - l);
  const f = (n: number) => l - a * Math.max(-1, Math.min(k(n) - 3, Math.min(9 - k(n), 1)));
  return hex(f(0) * 255, f(8) * 255, f(4) * 255);
}

function rgbToHsl(r: number, g: number, b: number): [number, number, number] {
  r /= 255;
  g /= 255;
  b /= 255;
  const max = Math.max(r, g, b);
  const min = Math.min(r, g, b);
  const l = (max + min) / 2;
  if (max === min) return [0, 0, l];
  const d = max - min;
  const s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
  const h = max === r ? ((g - b) / d + (g < b ? 6 : 0)) * 60 : max === g ? ((b - r) / d + 2) * 60 : ((r - g) / d + 4) * 60;
  return [h, s, l];
}

/** Relative luminance 0..1 of a #rrggbb colour. */
export function luminance(color: string): number {
  const n = parseInt(color.slice(1), 16);
  const ch = [(n >> 16) & 255, (n >> 8) & 255, n & 255].map((v) => {
    const c = v / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * ch[0] + 0.7152 * ch[1] + 0.0722 * ch[2];
}

/**
 * A palette from the photo's own colours: the strongest hue becomes the accent, a deep shade of
 * it the background, so the ad matches the photo. Grey photos get a gold accent.
 * `pixels` are [r, g, b] samples (a small downscaled copy of the photo is enough).
 */
export function paletteFromPixels(pixels: [number, number, number][]): Palette {
  const bins = new Array(12).fill(0);
  const sums = new Array(12).fill(0).map(() => [0, 0]);
  for (const [r, g, b] of pixels) {
    const [h, s, l] = rgbToHsl(r, g, b);
    if (s < 0.25 || l < 0.15 || l > 0.85) continue;
    const i = Math.floor(h / 30) % 12;
    const w = s * (1 - Math.abs(l - 0.5));
    bins[i] += w;
    sums[i][0] += s * w;
    sums[i][1] += l * w;
  }
  const best = bins.indexOf(Math.max(...bins));
  const total = bins.reduce((a, c) => a + c, 0);
  let hue = 42;
  let sat = 0.65;
  if (total > pixels.length * 0.02 && bins[best] > 0) {
    hue = best * 30 + 15;
    sat = Math.min(0.85, Math.max(0.5, sums[best][0] / bins[best]));
  }
  const bg = hslToHex(hue, Math.min(sat, 0.6), 0.13);
  const accent = hslToHex(hue, sat, 0.6);
  return {
    bg,
    band: hslToHex(hue, Math.min(sat, 0.55), 0.18),
    accent,
    accentText: luminance(accent) > 0.35 ? "#111111" : "#ffffff",
    title: hslToHex(hue, sat, 0.78),
    body: "#ffffff",
    muted: hslToHex(hue, 0.2, 0.75),
  };
}

/** Samples the photo (24×24) and builds its palette. */
export function paletteFromPhoto(img: CanvasImageSource & { width: number; height: number }): Palette {
  const c = document.createElement("canvas");
  c.width = 24;
  c.height = 24;
  const ctx = c.getContext("2d", { willReadFrequently: true });
  if (!ctx) return PALETTES.navy;
  ctx.drawImage(img, 0, 0, 24, 24);
  const d = ctx.getImageData(0, 0, 24, 24).data;
  const px: [number, number, number][] = [];
  for (let i = 0; i < d.length; i += 4) px.push([d[i], d[i + 1], d[i + 2]]);
  return paletteFromPixels(px);
}

// ---- design suggestions

function hash(s: string): number {
  let h = 2166136261;
  for (let i = 0; i < s.length; i++) h = Math.imul(h ^ s.charCodeAt(i), 16777619);
  return h >>> 0;
}

/**
 * Six different designs to pick from. The order depends on `seed` (project + photo), so each
 * campaign starts from a different look; `round` gives a fresh set for "More designs".
 * Every set uses all five layouts, and the photo's own colours lead when there is a photo.
 */
export function suggestDesigns(seed: string, hasPhoto: boolean, round = 0): AdDesign[] {
  const fixed: Exclude<PaletteId, "photo">[] = ["navy", "sunny", "white", "emerald", "maroon"];
  const h = hash(`${seed}#${round}`);
  const n = AD_LAYOUTS.length;
  const layouts = AD_LAYOUTS.map((_, i) => AD_LAYOUTS[(i + h) % n]);
  // (start + 2i) mod 5 visits every colour once, so the five layouts all get different colours.
  const start = (h >>> 8) % fixed.length;
  const out: AdDesign[] = layouts.map((layout, i) => ({ layout, palette: fixed[(start + i * 2) % fixed.length] }));
  const photoSlot = round % n;
  if (hasPhoto) out[photoSlot] = { layout: out[photoSlot].layout, palette: "photo" };
  // Sixth: the first layout again in a colour it doesn't already have.
  out.push({
    layout: layouts[0],
    palette: hasPhoto && photoSlot !== 0 ? "photo" : fixed[(start + 1) % fixed.length],
  });
  return out;
}

// ---- drawing

/**
 * Fonts for the ad. The wizard passes self-hosted Playfair Display (display) and Montserrat
 * (sans); without them we fall back to system fonts so drawing never fails.
 */
export type AdFonts = { display: string; sans: string };
export const FALLBACK_FONTS: AdFonts = {
  display: "Georgia, 'Times New Roman', serif",
  sans: "'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif",
};
let F: AdFonts = FALLBACK_FONTS;

type Img = CanvasImageSource & { width: number; height: number };
type Family = "display" | "sans";

const W = AD_WIDTH;
/** Canvas height of the image being drawn (feed 1350, Stories 1920). */
let H = AD_HEIGHT;
const PAD = 72;

/** The dealer's brand on the ad: logo and "Name · phone". Null = no brand kit. */
export type AdBrand = { line: string; logo: Img | null };
let B: AdBrand | null = null;
/** Extra space the bottom of a feed design keeps free for the brand row. */
let FOOT = 0;

function setBrand(brand: AdBrand | null | undefined) {
  B = brand && (brand.line.trim() || brand.logo) ? brand : null;
  FOOT = B ? 44 : 0;
}

/**
 * Logo on a white tile, then the brand line. Returns the row height (0 when there is no brand).
 * `x` is the left edge, or the centre when align is "center".
 */
function brandRow(
  ctx: CanvasRenderingContext2D,
  x: number,
  y: number,
  o: { h: number; size: number; color: string; maxW: number; align?: "left" | "center"; shadow?: boolean },
): number {
  if (!B) return 0;
  const gap = B.logo && B.line ? 16 : 0;
  let tileW = 0;
  let lw = 0;
  let lh = 0;
  if (B.logo) {
    const k = Math.min((o.h - 12) / B.logo.height, (o.h * 2.6) / B.logo.width);
    lw = Math.round(B.logo.width * k);
    lh = Math.round(B.logo.height * k);
    tileW = lw + 12;
  }
  setFont(ctx, 700, o.size);
  const textMax = Math.max(0, o.maxW - tileW - gap);
  const s = B.line ? fitFont(ctx, B.line, 700, o.size, textMax) : 0;
  const tw = B.line ? Math.min(ctx.measureText(B.line).width, textMax) : 0;
  const total = tileW + gap + tw;
  const left = o.align === "center" ? x - total / 2 : x;
  if (B.logo) {
    ctx.save();
    ctx.shadowColor = "rgba(0,0,0,0.25)";
    ctx.shadowBlur = 10;
    ctx.fillStyle = "#ffffff";
    roundRect(ctx, left, y, tileW, o.h, 10);
    ctx.fill();
    ctx.restore();
    ctx.drawImage(B.logo, left + 6, y + (o.h - lh) / 2, lw, lh);
  }
  if (B.line) {
    text(ctx, B.line, left + tileW + gap, y + (o.h - s) / 2, {
      size: s,
      weight: 700,
      color: o.color,
      maxW: textMax,
      shadow: o.shadow,
    });
  }
  return o.h;
}

function setFont(ctx: CanvasRenderingContext2D, weight: number, size: number, family: Family = "sans") {
  ctx.font = `${weight} ${size}px ${F[family]}`;
}

/** Letter spacing where the browser supports it (Chrome, Edge, Safari 17+); ignored elsewhere. */
function spacing(ctx: CanvasRenderingContext2D, px: number) {
  const c = ctx as CanvasRenderingContext2D & { letterSpacing?: string };
  if ("letterSpacing" in c) c.letterSpacing = `${px}px`;
}

/** Shrinks the font until `text` fits `maxWidth`. Returns the font size used. */
function fitFont(
  ctx: CanvasRenderingContext2D,
  text: string,
  weight: number,
  size: number,
  maxWidth: number,
  family: Family = "sans",
  min = 18,
) {
  let s = size;
  setFont(ctx, weight, s, family);
  while (s > min && ctx.measureText(text).width > maxWidth) {
    s -= 2;
    setFont(ctx, weight, s, family);
  }
  return s;
}

type TextOpts = {
  size: number;
  weight?: number;
  family?: Family;
  color: string;
  maxW: number;
  align?: CanvasTextAlign;
  /** Soft shadow for text on photos. */
  shadow?: boolean;
  /** Letter spacing in px (small caps labels). */
  track?: number;
};

/** Draws one line that fits `maxW`; returns the font size used (0 when text is empty). */
function text(ctx: CanvasRenderingContext2D, str: string, x: number, y: number, o: TextOpts): number {
  if (!str) return 0;
  ctx.save();
  spacing(ctx, o.track || 0);
  const s = fitFont(ctx, str, o.weight ?? 700, o.size, o.maxW, o.family);
  ctx.fillStyle = o.color;
  ctx.textAlign = o.align || "left";
  if (o.shadow) {
    ctx.shadowColor = "rgba(0,0,0,0.55)";
    ctx.shadowBlur = 14;
    ctx.shadowOffsetY = 2;
  }
  ctx.fillText(str, x, y);
  ctx.restore();
  return s;
}

/** Wraps `str` over up to `maxLines` lines; returns the height used (0 when empty). */
function para(ctx: CanvasRenderingContext2D, str: string, x: number, y: number, o: TextOpts & { lines?: number }): number {
  if (!str) return 0;
  const maxLines = o.lines ?? 2;
  setFont(ctx, o.weight ?? 700, o.size, o.family);
  const lines: string[] = [];
  for (const word of str.split(" ")) {
    const last = lines[lines.length - 1];
    if (last !== undefined && ctx.measureText(`${last} ${word}`).width <= o.maxW) lines[lines.length - 1] = `${last} ${word}`;
    else lines.push(word);
  }
  if (lines.length > maxLines) {
    lines.length = maxLines;
    lines[maxLines - 1] = `${lines[maxLines - 1].replace(/[\s,.:;-]+$/, "")}…`;
  }
  const lh = Math.round(o.size * 1.24);
  lines.forEach((l, i) => text(ctx, l, x, y + i * lh, o));
  return lines.length * lh;
}

function roundRect(ctx: CanvasRenderingContext2D, x: number, y: number, w: number, h: number, r: number) {
  ctx.beginPath();
  ctx.moveTo(x + r, y);
  ctx.arcTo(x + w, y, x + w, y + h, r);
  ctx.arcTo(x + w, y + h, x, y + h, r);
  ctx.arcTo(x, y + h, x, y, r);
  ctx.arcTo(x, y, x + w, y, r);
  ctx.closePath();
}

// ---- icons (drawn, so they look the same on every phone, unlike emoji)

function pinIcon(ctx: CanvasRenderingContext2D, x: number, y: number, size: number, color: string) {
  const r = size * 0.34;
  const cx = x + size / 2;
  const cy = y + r + size * 0.04;
  ctx.save();
  ctx.fillStyle = color;
  ctx.beginPath();
  ctx.arc(cx, cy, r, Math.PI * 0.85, Math.PI * 2.15);
  ctx.lineTo(cx, y + size);
  ctx.closePath();
  ctx.fill();
  ctx.globalCompositeOperation = "destination-out";
  ctx.beginPath();
  ctx.arc(cx, cy, r * 0.42, 0, Math.PI * 2);
  ctx.fill();
  ctx.restore();
}

function checkIcon(ctx: CanvasRenderingContext2D, x: number, y: number, size: number, color: string) {
  ctx.save();
  ctx.strokeStyle = color;
  ctx.lineWidth = Math.max(3, size * 0.16);
  ctx.lineCap = "round";
  ctx.lineJoin = "round";
  ctx.beginPath();
  ctx.moveTo(x + size * 0.12, y + size * 0.55);
  ctx.lineTo(x + size * 0.4, y + size * 0.8);
  ctx.lineTo(x + size * 0.9, y + size * 0.22);
  ctx.stroke();
  ctx.restore();
}

/** Generic chat bubble (not a brand logo). */
function chatIcon(ctx: CanvasRenderingContext2D, x: number, y: number, size: number, color: string) {
  const r = size * 0.44;
  const cx = x + size / 2;
  const cy = y + size / 2;
  ctx.save();
  ctx.fillStyle = color;
  ctx.beginPath();
  ctx.arc(cx, cy, r, Math.PI * 0.75, Math.PI * 2.6);
  ctx.lineTo(x + size * 0.08, y + size * 0.98);
  ctx.closePath();
  ctx.fill();
  ctx.restore();
}

/** Pin + location on one line; returns the height used. */
function locationLine(ctx: CanvasRenderingContext2D, loc: string, x: number, y: number, o: TextOpts): number {
  if (!loc) return 0;
  const icon = Math.round(o.size * 0.95);
  const align = o.align || "left";
  setFont(ctx, o.weight ?? 600, o.size, o.family);
  const tw = Math.min(ctx.measureText(loc).width, o.maxW - icon - 12);
  const total = icon + 12 + tw;
  const left = align === "center" ? x - total / 2 : align === "right" ? x - total : x;
  pinIcon(ctx, left, y + (o.size - icon) / 2 + 2, icon, o.color);
  text(ctx, loc, left + icon + 12, y, { ...o, align: "left", maxW: o.maxW - icon - 12 });
  return Math.round(o.size * 1.4);
}

/** Features with check marks, in one row (wrapping to a second); returns the height used. */
function featureRow(
  ctx: CanvasRenderingContext2D,
  items: string[],
  x: number,
  y: number,
  maxW: number,
  size: number,
  color: string,
  checkColor: string,
  align: "left" | "center" = "left",
): number {
  if (!items.length) return 0;
  setFont(ctx, 600, size);
  const gap = 34;
  const icon = size;
  const widths = items.map((it) => icon + 10 + ctx.measureText(it).width);
  const rows: number[][] = [[]];
  let rowW = 0;
  widths.forEach((w, i) => {
    if (rows[rows.length - 1].length && rowW + gap + w > maxW) {
      rows.push([]);
      rowW = 0;
    }
    rowW += (rows[rows.length - 1].length ? gap : 0) + w;
    rows[rows.length - 1].push(i);
  });
  const lh = Math.round(size * 1.6);
  rows.forEach((row, r) => {
    const total = row.reduce((a, i, k) => a + widths[i] + (k ? gap : 0), 0);
    let cx = align === "center" ? x - total / 2 : x;
    for (const i of row) {
      checkIcon(ctx, cx, y + r * lh + 2, icon, checkColor);
      text(ctx, items[i], cx + icon + 10, y + r * lh, { size, weight: 600, color, maxW: maxW - icon - 10 });
      cx += widths[i] + gap;
    }
  });
  return rows.length * lh;
}

/** Rounded label; returns its height. */
function pill(
  ctx: CanvasRenderingContext2D,
  str: string,
  x: number,
  y: number,
  o: { size: number; bg: string; fg: string; maxW: number; align?: "left" | "center"; track?: number },
): number {
  if (!str) return 0;
  ctx.save();
  spacing(ctx, o.track ?? 1);
  const s = fitFont(ctx, str, 700, o.size, o.maxW - o.size * 1.6);
  const w = ctx.measureText(str).width + s * 1.6;
  const h = Math.round(s * 1.9);
  const left = o.align === "center" ? x - w / 2 : x;
  ctx.fillStyle = o.bg;
  roundRect(ctx, left, y, w, h, h / 2);
  ctx.fill();
  ctx.fillStyle = o.fg;
  ctx.fillText(str, left + s * 0.8, y + (h - s) / 2 + 1);
  ctx.restore();
  return h;
}

/** Call-to-action button with an icon and a soft shadow; returns its height. */
function button(
  ctx: CanvasRenderingContext2D,
  str: string,
  x: number,
  y: number,
  o: { size: number; bg: string; fg: string; maxW: number; align?: "left" | "center"; full?: boolean },
): number {
  if (!str) return 0;
  const icon = Math.round(o.size * 1.05);
  const padX = Math.round(o.size * 1.1);
  const s = fitFont(ctx, str, 800, o.size, o.maxW - padX * 2 - icon - 14);
  const tw = ctx.measureText(str).width;
  const w = o.full ? o.maxW : tw + padX * 2 + icon + 14;
  const h = Math.round(s * 2.3);
  const left = o.align === "center" ? x - w / 2 : x;
  ctx.save();
  ctx.shadowColor = "rgba(0,0,0,0.28)";
  ctx.shadowBlur = 18;
  ctx.shadowOffsetY = 6;
  ctx.fillStyle = o.bg;
  roundRect(ctx, left, y, w, h, Math.min(18, h / 2));
  ctx.fill();
  ctx.restore();
  const contentW = icon + 14 + tw;
  const cx = left + (w - contentW) / 2;
  chatIcon(ctx, cx, y + (h - icon) / 2, icon, o.fg);
  setFont(ctx, 800, s);
  ctx.fillStyle = o.fg;
  ctx.textAlign = "left";
  ctx.fillText(str, cx + icon + 14, y + (h - s) / 2 + 1);
  return h;
}

/** Diagonal corner ribbon for the dealer's offer. */
function ribbon(ctx: CanvasRenderingContext2D, str: string, bg: string, fg: string) {
  if (!str) return;
  ctx.save();
  ctx.translate(W, 0);
  ctx.rotate(Math.PI / 4);
  ctx.shadowColor = "rgba(0,0,0,0.3)";
  ctx.shadowBlur = 12;
  ctx.fillStyle = bg;
  ctx.fillRect(-280, 160, 560, 66);
  ctx.shadowColor = "transparent";
  fitFont(ctx, str, 800, 28, 340);
  ctx.fillStyle = fg;
  ctx.textAlign = "center";
  ctx.fillText(str, 0, 178);
  ctx.restore();
}

/** Draws `img` to cover the box, slightly brighter and richer (as ad designers do). */
function photoBox(ctx: CanvasRenderingContext2D, img: Img, x: number, y: number, w: number, h: number) {
  ctx.save();
  ctx.beginPath();
  ctx.rect(x, y, w, h);
  ctx.clip();
  ctx.filter = "contrast(1.06) saturate(1.14) brightness(1.02)";
  drawCover(ctx, img, x, y, w, h);
  ctx.filter = "none";
  // Soft vignette keeps the eye on the middle of the photo.
  const v = ctx.createRadialGradient(x + w / 2, y + h / 2, Math.min(w, h) * 0.35, x + w / 2, y + h / 2, Math.max(w, h) * 0.75);
  v.addColorStop(0, "rgba(0,0,0,0)");
  v.addColorStop(1, "rgba(0,0,0,0.28)");
  ctx.fillStyle = v;
  ctx.fillRect(x, y, w, h);
  ctx.restore();
}

/** Simple drawn buildings for users with no photo yet (always labelled as an illustration). */
function drawIllustration(ctx: CanvasRenderingContext2D, x: number, y: number, w: number, h: number, ptype: string) {
  ctx.save();
  ctx.beginPath();
  ctx.rect(x, y, w, h);
  ctx.clip();
  const sky = ctx.createLinearGradient(0, y, 0, y + h);
  sky.addColorStop(0, "#4f97dc");
  sky.addColorStop(1, "#d6ecfb");
  ctx.fillStyle = sky;
  ctx.fillRect(x, y, w, h);
  const ground = y + h - Math.min(60, h * 0.07);
  ctx.fillStyle = "#5f8f4e";
  ctx.fillRect(x, ground, w, y + h - ground);
  if (ptype === "Plot") {
    const gw = w * 0.8;
    const gx = x + (w - gw) / 2;
    const gh = Math.min(300, h * 0.4);
    ctx.fillStyle = "#7fb069";
    ctx.fillRect(gx, ground - gh, gw, gh);
    ctx.fillStyle = "#efe6c8";
    const cw = (gw - 40) / 4;
    for (let r = 0; r < 3; r++)
      for (let c = 0; c < 4; c++) ctx.fillRect(gx + 20 + c * cw + 6, ground - gh + 20 + r * (gh / 3.2), cw - 12, gh / 4.2);
  } else {
    const towers = [
      [0.1, 0.45, 0.2],
      [0.36, 0.72, 0.26],
      [0.68, 0.56, 0.22],
    ];
    for (const [fx, fh, fw] of towers) {
      const tx = x + w * fx;
      const tw = w * fw;
      const th = (ground - y) * fh;
      const ty = ground - th;
      ctx.fillStyle = "#e9edf2";
      ctx.fillRect(tx, ty, tw, th);
      ctx.fillStyle = "#b9c3cf";
      ctx.fillRect(tx + tw, ty + 12, tw * 0.2, th - 12);
      const cols = 4;
      const cw = (tw - 24) / cols;
      for (let r = 0; ty + 20 + r * 36 < ground - 24; r++)
        for (let c = 0; c < cols; c++) {
          ctx.fillStyle = (r * 7 + c * 3) % 5 < 2 ? "#fff3c4" : "#7fa6c9";
          ctx.fillRect(tx + 12 + c * cw + 3, ty + 20 + r * 36, cw - 6, 22);
        }
    }
  }
  ctx.restore();
}

function picture(ctx: CanvasRenderingContext2D, photo: Img | null, x: number, y: number, w: number, h: number, ptype: string) {
  if (photo) photoBox(ctx, photo, x, y, w, h);
  else drawIllustration(ctx, x, y, w, h, ptype);
}

function footer(
  ctx: CanvasRenderingContext2D,
  t: AdText,
  hasPhoto: boolean,
  color: string,
  x = PAD,
  align: CanvasTextAlign = "left",
  strong = color,
  shadow = false,
) {
  const foot = [t.rera, hasPhoto ? "" : "Illustration for reference. Actual project may differ."].filter(Boolean).join("   ·   ");
  if (B) brandRow(ctx, x, H - 108, { h: 56, size: 27, color: strong, maxW: W - PAD * 2, align: align === "center" ? "center" : "left", shadow });
  text(ctx, foot, x, B ? H - 40 : H - 46, { size: B ? 19 : 21, weight: 500, color, maxW: W - PAD * 2, align });
}

function shade(ctx: CanvasRenderingContext2D, y0: number, y1: number, from: number, to: number) {
  const g = ctx.createLinearGradient(0, y0, 0, y1);
  g.addColorStop(0, `rgba(0,0,0,${from})`);
  g.addColorStop(1, `rgba(0,0,0,${to})`);
  ctx.fillStyle = g;
  ctx.fillRect(0, Math.min(y0, y1), W, Math.abs(y1 - y0));
}

/** WCAG contrast ratio between two #rrggbb colours (1..21). */
export function contrast(a: string, b: string): number {
  const [x, y] = [luminance(a), luminance(b)].sort((m, n) => n - m);
  return (x + 0.05) / (y + 0.05);
}

/** `color` if it reads on `bg`, else white or near-black, whichever reads better. */
export function readableOn(color: string, bg: string, min = 4.5): string {
  if (contrast(color, bg) >= min) return color;
  return contrast("#ffffff", bg) >= contrast("#111111", bg) ? "#ffffff" : "#111111";
}

/** Colours for text and buttons on a solid background, all checked for contrast. */
function inkOn(p: Palette, bg: string) {
  const btn = [p.accent, p.title, p.band, "#ffffff", "#111111"].find((c) => contrast(c, bg) >= 2.2) || "#ffffff";
  return {
    title: readableOn(p.title, bg),
    body: readableOn(p.body, bg),
    muted: readableOn(p.muted, bg, 3),
    accent: readableOn(p.accent, bg, 3),
    button: btn,
    buttonText: readableOn(p.accentText, btn),
    onDark: luminance(bg) < 0.3,
  };
}

/** Accent that reads on a dark photo shade (dark accents fall back to the light title colour). */
function lightAccent(p: Palette): string {
  if (luminance(p.accent) > 0.3) return p.accent;
  return luminance(p.title) > 0.3 ? p.title : "#ffd76a";
}

/** Thin accent rule, a classic premium detail. */
function rule(ctx: CanvasRenderingContext2D, x: number, y: number, w: number, color: string, align: "left" | "center" = "left") {
  ctx.fillStyle = color;
  ctx.fillRect(align === "center" ? x - w / 2 : x, y, w, 4);
}

// ---- layouts (1080×1350)

/** Photo + strip: photo with the project name on it, details on a colour strip below. */
function layoutBand(ctx: CanvasRenderingContext2D, photo: Img | null, t: AdText, p: Palette, ptype: string) {
  const ph = 790;
  picture(ctx, photo, 0, 0, W, ph, ptype);
  shade(ctx, 0, 230, 0.55, 0);
  shade(ctx, ph - 330, ph, 0, 0.72);
  text(ctx, t.developer.replace(/^by /, "").toUpperCase(), PAD, 60, { size: 24, weight: 700, color: "#ffffff", maxW: W - PAD * 2 - 200, track: 4, shadow: true });
  const acc = lightAccent(p);
  let y = ph - 250;
  y += pill(ctx, t.unit, PAD, y, { size: 30, bg: acc, fg: readableOn(p.accentText, acc), maxW: W - PAD * 2 }) + 16;
  text(ctx, t.project, PAD, y, { size: 96, weight: 800, family: "display", color: "#ffffff", maxW: W - PAD * 2, shadow: true });
  ribbon(ctx, t.offer, acc, readableOn(p.accentText, acc));

  ctx.fillStyle = p.band;
  ctx.fillRect(0, ph, W, H - ph);
  const k = inkOn(p, p.band);
  ctx.fillStyle = k.button;
  ctx.fillRect(0, ph, W, 6);
  y = ph + 40;
  const hh = para(ctx, t.headline, PAD, y, { size: 36, weight: 600, color: k.body, maxW: W - PAD * 2, lines: 2 });
  if (hh) y += hh + 14;
  if (text(ctx, t.price, PAD, y, { size: hh ? 64 : 74, weight: 800, color: k.title, maxW: W - PAD * 2 })) y += hh ? 82 : 94;
  y += locationLine(ctx, t.location, PAD, y, { size: 36, weight: 600, color: k.body, maxW: W - PAD * 2 });
  y += featureRow(ctx, t.highlights, PAD, y + 4, W - PAD * 2, 28, k.body, k.accent);
  button(ctx, t.cta, PAD, Math.max(y + 10, H - 196 - FOOT), { size: 32, bg: k.button, fg: k.buttonText, maxW: W - PAD * 2 });
  footer(ctx, t, !!photo, k.muted, PAD, "left", k.title);
}

/** Full photo: the photo fills the ad, text sits on a deep fade at the bottom. */
function layoutOverlay(ctx: CanvasRenderingContext2D, photo: Img | null, t: AdText, p: Palette, ptype: string) {
  picture(ctx, photo, 0, 0, W, H, ptype);
  shade(ctx, 0, 260, 0.6, 0);
  shade(ctx, H * 0.36, H, 0, 0.92);
  const acc = lightAccent(p);
  text(ctx, t.developer.replace(/^by /, "").toUpperCase(), PAD, 60, { size: 24, weight: 700, color: "#ffffff", maxW: W - PAD * 2 - 200, track: 4, shadow: true });
  ribbon(ctx, t.offer, acc, readableOn(p.accentText, acc));
  let y = t.headline ? H - 690 : H - 600;
  y += pill(ctx, t.unit, PAD, y, { size: 30, bg: acc, fg: readableOn(p.accentText, acc), maxW: W - PAD * 2 }) + 18;
  if (text(ctx, t.project, PAD, y, { size: 108, weight: 800, family: "display", color: "#ffffff", maxW: W - PAD * 2, shadow: true })) y += 128;
  const hh = para(ctx, t.headline, PAD, y, { size: 38, weight: 600, color: "#ffffff", maxW: W - PAD * 2, lines: 2, shadow: true });
  if (hh) y += hh + 18;
  rule(ctx, PAD, y, 110, acc);
  y += 26;
  if (text(ctx, t.price, PAD, y, { size: 56, weight: 800, color: acc, maxW: W - PAD * 2, shadow: true })) y += 74;
  y += locationLine(ctx, t.location, PAD, y, { size: 34, weight: 600, color: "#ffffff", maxW: W - PAD * 2, shadow: true });
  y += featureRow(ctx, t.highlights, PAD, y + 4, W - PAD * 2, 28, "#ffffff", acc);
  button(ctx, t.cta, PAD, Math.max(y + 10, H - 190 - FOOT), { size: 32, bg: acc, fg: readableOn(p.accentText, acc), maxW: W - PAD * 2 });
  footer(ctx, t, !!photo, "rgba(255,255,255,0.78)", PAD, "left", "#ffffff", true);
}

/** Framed: a centred, symmetric premium layout with the photo inside a fine border. */
function layoutFrame(ctx: CanvasRenderingContext2D, photo: Img | null, t: AdText, p: Palette, ptype: string) {
  ctx.fillStyle = p.bg;
  ctx.fillRect(0, 0, W, H);
  const k = inkOn(p, p.bg);
  const cx = W / 2;
  // Fine double border.
  ctx.strokeStyle = k.accent;
  ctx.lineWidth = 2;
  ctx.strokeRect(26, 26, W - 52, H - 52);
  ctx.strokeRect(36, 36, W - 72, H - 72);
  text(ctx, t.developer.replace(/^by /, "").toUpperCase(), cx, 70, { size: 22, weight: 700, color: k.muted, maxW: W - PAD * 2, align: "center", track: 5 });
  text(ctx, t.project, cx, 104, { size: 84, weight: 800, family: "display", color: k.title, maxW: W - PAD * 2, align: "center" });
  text(ctx, t.unit.toUpperCase(), cx, 206, { size: 28, weight: 700, color: k.body, maxW: W - PAD * 2, align: "center", track: 3 });
  const fx = PAD;
  const fy = 262;
  const fw = W - PAD * 2;
  const fh = t.headline ? 540 : 600;
  picture(ctx, photo, fx, fy, fw, fh, ptype);
  ctx.strokeStyle = k.button;
  ctx.lineWidth = 6;
  ctx.strokeRect(fx, fy, fw, fh);
  if (t.offer) pill(ctx, t.offer, cx, fy + fh - 34, { size: 28, bg: k.button, fg: k.buttonText, maxW: fw - 60, align: "center" });
  let y = fy + fh + (t.offer ? 48 : 36);
  const hh = para(ctx, t.headline, cx, y, { size: 34, weight: 600, color: k.body, maxW: W - PAD * 2 - 20, align: "center", lines: 2 });
  if (hh) y += hh + 10;
  if (text(ctx, t.price, cx, y, { size: 60, weight: 800, color: k.title, maxW: W - PAD * 2, align: "center" })) y += 76;
  y += locationLine(ctx, t.location, cx, y, { size: 32, weight: 600, color: k.body, maxW: W - PAD * 2, align: "center" });
  y += featureRow(ctx, t.highlights, cx, y, W - PAD * 2, 26, k.body, k.accent, "center");
  button(ctx, t.cta, cx, Math.max(y + 6, H - 196 - FOOT), { size: 30, bg: k.button, fg: k.buttonText, maxW: W - PAD * 2 - 40, align: "center" });
  footer(ctx, t, !!photo, k.muted, cx, "center", k.title);
}

/** Side by side: tall photo on the left, a clean column of details on the right. */
function layoutSplit(ctx: CanvasRenderingContext2D, photo: Img | null, t: AdText, p: Palette, ptype: string) {
  const pw = 590;
  picture(ctx, photo, 0, 0, pw, H, ptype);
  ctx.fillStyle = p.bg;
  ctx.fillRect(pw, 0, W - pw, H);
  const k = inkOn(p, p.bg);
  ctx.fillStyle = k.button;
  ctx.fillRect(pw, 0, 8, H);
  const x = pw + 52;
  const cw = W - x - 46;
  let y = 84;
  if (text(ctx, t.developer.replace(/^by /, "").toUpperCase(), x, y, { size: 20, weight: 700, color: k.muted, maxW: cw, track: 3 })) y += 44;
  y += para(ctx, t.project, x, y, { size: 66, weight: 800, family: "display", color: k.title, maxW: cw, lines: 3 }) + 12;
  rule(ctx, x, y, 80, k.button);
  y += 30;
  if (text(ctx, t.unit, x, y, { size: 32, weight: 700, color: k.body, maxW: cw })) y += 54;
  const hh = para(ctx, t.headline, x, y, { size: 28, weight: 500, color: k.body, maxW: cw, lines: 3 });
  if (hh) y += hh + 18;
  if (text(ctx, t.price, x, y, { size: 44, weight: 800, color: k.onDark ? k.title : k.accent, maxW: cw })) y += 64;
  y += locationLine(ctx, t.location, x, y, { size: 30, weight: 600, color: k.body, maxW: cw });
  for (const h of t.highlights) {
    checkIcon(ctx, x, y + 2, 26, k.accent);
    text(ctx, h, x + 38, y, { size: 26, weight: 600, color: k.body, maxW: cw - 38 });
    y += 42;
  }
  if (t.offer) {
    y += 12;
    y += pill(ctx, t.offer, x, y, { size: 24, bg: k.button, fg: k.buttonText, maxW: cw }) + 10;
  }
  // CTA: one line if it fits, else two.
  const cta = t.cta;
  setFont(ctx, 800, 30);
  const fits = ctx.measureText(cta).width <= cw - 40;
  const half = fits ? -1 : cta.lastIndexOf(" ", Math.ceil(cta.length / 2) + 4);
  const [a, b] = half > 0 ? [cta.slice(0, half), cta.slice(half + 1)] : [cta, ""];
  const bh = b ? 116 : 74;
  const by = Math.max(y + 14, H - 150 - FOOT - bh);
  ctx.save();
  ctx.shadowColor = "rgba(0,0,0,0.25)";
  ctx.shadowBlur = 16;
  ctx.shadowOffsetY = 5;
  ctx.fillStyle = k.button;
  roundRect(ctx, x, by, cw, bh, 16);
  ctx.fill();
  ctx.restore();
  text(ctx, a, x + 20, by + 20, { size: 30, weight: 800, color: k.buttonText, maxW: cw - 40 });
  if (b) text(ctx, b, x + 20, by + 62, { size: 30, weight: 800, color: k.buttonText, maxW: cw - 40 });
  const foot = [t.rera, photo ? "" : "Illustration for reference."].filter(Boolean).join(" · ");
  brandRow(ctx, x, H - 160, { h: 52, size: 24, color: k.title, maxW: cw });
  para(ctx, foot, x, H - 84, { size: 19, weight: 500, color: k.muted, maxW: cw, lines: 2 });
}

/** Poster: photo on top of a curved colour panel, everything centred. */
function layoutPoster(ctx: CanvasRenderingContext2D, photo: Img | null, t: AdText, p: Palette, ptype: string) {
  const ph = 840;
  picture(ctx, photo, 0, 0, W, ph, ptype);
  shade(ctx, 0, t.headline ? 360 : 260, 0.62, 0);
  text(ctx, t.project, W - PAD, 54, { size: 78, weight: 800, family: "display", color: "#ffffff", maxW: W - PAD * 2, align: "right", shadow: true });
  let ty = 150;
  if (text(ctx, t.developer.replace(/^by /, "").toUpperCase(), W - PAD, ty, { size: 22, weight: 700, color: "#ffffff", maxW: W - PAD * 2, align: "right", track: 4, shadow: true })) ty += 44;
  para(ctx, t.headline, W - PAD, ty, { size: 34, weight: 600, color: "#ffffff", maxW: W - PAD * 2 - 120, align: "right", lines: 2, shadow: true });
  ctx.fillStyle = p.band;
  ctx.beginPath();
  ctx.moveTo(0, ph - 30);
  ctx.quadraticCurveTo(W / 2, ph - 170, W, ph - 30);
  ctx.lineTo(W, H);
  ctx.lineTo(0, H);
  ctx.closePath();
  ctx.fill();
  const k = inkOn(p, p.band);
  const cx = W / 2;
  let y = ph - 74;
  y += pill(ctx, t.unit, cx, y, { size: 32, bg: k.button, fg: k.buttonText, maxW: W - PAD * 2, align: "center" }) + 26;
  if (text(ctx, t.price, cx, y, { size: 66, weight: 800, color: k.title, maxW: W - PAD * 2, align: "center" })) y += 84;
  y += locationLine(ctx, t.location, cx, y, { size: 34, weight: 600, color: k.body, maxW: W - PAD * 2, align: "center" });
  y += featureRow(ctx, t.highlights, cx, y, W - PAD * 2, 27, k.body, k.accent, "center");
  if (t.offer && text(ctx, t.offer, cx, y, { size: 30, weight: 800, color: k.accent, maxW: W - PAD * 2, align: "center" })) y += 50;
  button(ctx, t.cta, cx, Math.max(y + 8, H - 190 - FOOT), { size: 31, bg: k.button, fg: k.buttonText, maxW: W - PAD * 2, align: "center" });
  footer(ctx, t, !!photo, k.muted, cx, "center", k.title);
}

/**
 * Stories / Reels (1080×1920): the photo fills the screen and the design's colours carry over, so
 * it matches its feed design. Text stays out of the areas the apps cover at the top and bottom.
 */
function layoutStory(ctx: CanvasRenderingContext2D, photo: Img | null, t: AdText, p: Palette, ptype: string) {
  picture(ctx, photo, 0, 0, W, H, ptype);
  shade(ctx, 0, 560, 0.62, 0);
  shade(ctx, H * 0.4, H, 0, 0.93);
  const acc = lightAccent(p);
  const accText = readableOn(p.accentText, acc);
  let ty = STORY_SAFE_TOP + 10;
  if (text(ctx, t.developer.replace(/^by /, "").toUpperCase(), PAD, ty, { size: 26, weight: 700, color: "#ffffff", maxW: W - PAD * 2, track: 4, shadow: true })) ty += 50;
  pill(ctx, t.unit, PAD, ty, { size: 32, bg: acc, fg: accText, maxW: W - PAD * 2 });
  if (t.offer) pill(ctx, t.offer, PAD, ty + 80, { size: 28, bg: "#ffffff", fg: "#111111", maxW: W - PAD * 2 });

  // Bottom block, laid out upwards from the bottom safe line. The RERA line sits inside the
  // safe area too (it is required on the ad, and the reply bar would cover it below that line).
  const foot = [t.rera, photo ? "" : "Illustration for reference. Actual project may differ."].filter(Boolean).join("   ·   ");
  const brandH = B ? 76 : 0;
  const bottom = H - STORY_SAFE_BOTTOM - (foot ? 46 : 0) - brandH;
  setFont(ctx, 600, 40);
  const headLines = t.headline ? Math.min(2, Math.ceil(ctx.measureText(t.headline).width / (W - PAD * 2))) : 0;
  const blockH =
    (t.project ? 140 : 0) +
    (headLines ? headLines * 50 + 20 : 0) +
    30 +
    (t.price ? 80 : 0) +
    (t.location ? 52 : 0) +
    (t.highlights.length ? 50 : 0) +
    90;
  let y = bottom - blockH;
  if (text(ctx, t.project, PAD, y, { size: 116, weight: 800, family: "display", color: "#ffffff", maxW: W - PAD * 2, shadow: true })) y += 140;
  const hh = para(ctx, t.headline, PAD, y, { size: 40, weight: 600, color: "#ffffff", maxW: W - PAD * 2, lines: 2, shadow: true });
  if (hh) y += hh + 20;
  rule(ctx, PAD, y, 120, acc);
  y += 30;
  if (text(ctx, t.price, PAD, y, { size: 62, weight: 800, color: acc, maxW: W - PAD * 2, shadow: true })) y += 80;
  y += locationLine(ctx, t.location, PAD, y, { size: 36, weight: 600, color: "#ffffff", maxW: W - PAD * 2, shadow: true });
  y += featureRow(ctx, t.highlights, PAD, y, W - PAD * 2, 30, "#ffffff", acc);
  button(ctx, t.cta, PAD, Math.min(y + 8, bottom - 80), { size: 34, bg: acc, fg: accText, maxW: W - PAD * 2 });
  brandRow(ctx, PAD, bottom + 16, { h: 60, size: 30, color: "#ffffff", maxW: W - PAD * 2, shadow: true });
  text(ctx, foot, PAD, bottom + 16 + brandH, { size: 22, weight: 500, color: "rgba(255,255,255,0.8)", maxW: W - PAD * 2 });
}

const LAYOUTS: Record<AdLayout, typeof layoutBand> = {
  band: layoutBand,
  overlay: layoutOverlay,
  frame: layoutFrame,
  split: layoutSplit,
  poster: layoutPoster,
};

/** Resolves a palette id ("photo" needs the photo's palette; falls back to navy). */
export function paletteOf(id: PaletteId, photoPalette?: Palette | null): Palette {
  return id === "photo" ? photoPalette || PALETTES.navy : PALETTES[id];
}

/**
 * Draws the ad on a 1080×1350 canvas. `photo` null → a drawn illustration with a disclaimer.
 * Text always sits on a solid band or a dark shade, so it stays readable on any photo.
 */
export function drawAdImage(
  canvas: HTMLCanvasElement,
  photo: Img | null,
  t: AdText,
  design: AdDesign,
  ptype = "Flat",
  photoPalette?: Palette | null,
  fonts?: AdFonts,
  brand?: AdBrand | null,
) {
  H = AD_HEIGHT;
  canvas.width = W;
  canvas.height = H;
  const ctx = canvas.getContext("2d");
  if (!ctx) return;
  F = fonts || FALLBACK_FONTS;
  setBrand(brand);
  try {
    const p = paletteOf(design.palette, photoPalette);
    ctx.textBaseline = "top";
    ctx.textAlign = "left";
    ctx.fillStyle = p.bg;
    ctx.fillRect(0, 0, W, H);
    LAYOUTS[design.layout](ctx, photo, t, p, ptype);
  } finally {
    setBrand(null);
  }
}

/** Draws the 9:16 Stories version of a design (same colours, full-screen photo). */
export function drawStoryImage(
  canvas: HTMLCanvasElement,
  photo: Img | null,
  t: AdText,
  design: AdDesign,
  ptype = "Flat",
  photoPalette?: Palette | null,
  fonts?: AdFonts,
  brand?: AdBrand | null,
) {
  H = STORY_HEIGHT;
  setBrand(brand);
  try {
    canvas.width = W;
    canvas.height = H;
    const ctx = canvas.getContext("2d");
    if (!ctx) return;
    F = fonts || FALLBACK_FONTS;
    const p = paletteOf(design.palette, photoPalette);
    ctx.textBaseline = "top";
    ctx.textAlign = "left";
    ctx.fillStyle = p.bg;
    ctx.fillRect(0, 0, W, H);
    layoutStory(ctx, photo, t, p, ptype);
  } finally {
    H = AD_HEIGHT;
    setBrand(null);
  }
}

/** Renders the Stories version as a JPG file ready for upload. */
export async function renderStoryImageFile(
  photo: Img | null,
  t: AdText,
  design: AdDesign,
  ptype?: string,
  photoPalette?: Palette | null,
  fonts?: AdFonts,
  brand?: AdBrand | null,
): Promise<File> {
  const canvas = document.createElement("canvas");
  drawStoryImage(canvas, photo, t, design, ptype, photoPalette, fonts, brand);
  const blob = await canvasToJpeg(canvas, 0.9);
  const slug = (t.project || "ad").toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "") || "ad";
  return new File([blob], `${slug}-${design.layout}-story.jpg`, { type: "image/jpeg" });
}

/**
 * The designs Meta tests: the user's pick first, then up to two more from the suggestions, each
 * with a different layout so Meta compares genuinely different looks.
 */
export function designsToTest(chosen: AdDesign, suggestions: AdDesign[], count = 3): AdDesign[] {
  const out: AdDesign[] = [chosen];
  for (const d of suggestions) {
    if (out.length >= count) break;
    if (out.some((o) => o.layout === d.layout)) continue;
    out.push(d);
  }
  return out;
}

/** Renders the ad and returns it as a JPG file ready for upload. */
export async function renderAdImageFile(
  photo: Img | null,
  t: AdText,
  design: AdDesign,
  ptype?: string,
  photoPalette?: Palette | null,
  fonts?: AdFonts,
  brand?: AdBrand | null,
): Promise<File> {
  const canvas = document.createElement("canvas");
  drawAdImage(canvas, photo, t, design, ptype, photoPalette, fonts, brand);
  const blob = await canvasToJpeg(canvas, 0.93);
  const slug = (t.project || "ad").toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "") || "ad";
  return new File([blob], `${slug}-${design.layout}-ad.jpg`, { type: "image/jpeg" });
}

// ---- Reels (1080×1920 video frames)

/** Meta covers these parts of a Reel (profile and caption at the bottom, header at the top, buttons on the right). */
export const REEL_SAFE = { top: 0.14, bottom: 0.35, side: 0.06 } as const;
/** The last seconds of the Reel show the call-to-action card. */
export const REEL_END_SEC = 3;
/** Shorter clips skip the end card (it would cover most of the video). */
export const REEL_END_MIN_CLIP = 8;

/** A video frame, or any drawable, with its display size. */
export type ReelSource = { src: CanvasImageSource; width: number; height: number };

let blurCanvas: HTMLCanvasElement | OffscreenCanvas | null = null;

/** True when the frame is close enough to 9:16 to fill the screen. */
export function fillsReel(width: number, height: number): boolean {
  if (!width || !height) return false;
  return Math.abs(width / height - 9 / 16) / (9 / 16) <= 0.08;
}

/**
 * How a source frame sits in the 9:16 Reel.
 * - cover: already ~9:16, fill the screen.
 * - contain: taller than wide (4:5, 3:4, …). Show the whole frame so baked-in
 *   headlines stay visible. Cover would crop the left and right edges.
 * - blur: landscape or square, shown whole over a soft copy (those clips are
 *   too wide to fill a phone without losing most of the picture).
 */
export type ReelFrameFit = "cover" | "contain" | "blur";

export function reelFrameFit(width: number, height: number): ReelFrameFit {
  if (fillsReel(width, height)) return "cover";
  if (width > 0 && height > width) return "contain";
  return "blur";
}

/** Frame background: 9:16 fills; other vertical video is shown whole; wide clips use a soft copy. */
function reelBackground(ctx: CanvasRenderingContext2D, f: ReelSource | null, p: Palette) {
  ctx.fillStyle = p.bg;
  ctx.fillRect(0, 0, W, H);
  if (!f || !f.width || !f.height) return;
  const img = f.src;
  const fit = reelFrameFit(f.width, f.height);
  if (fit === "cover") {
    const s = Math.max(W / f.width, H / f.height);
    ctx.drawImage(img, (f.width - W / s) / 2, (f.height - H / s) / 2, W / s, H / s, 0, 0, W, H);
    return;
  }
  if (fit === "contain") {
    // Full width (or height), centred. Solid bars, no blurred letterbox.
    ctx.fillStyle = "#000000";
    ctx.fillRect(0, 0, W, H);
    const s = Math.min(W / f.width, H / f.height);
    const w = f.width * s;
    const h = f.height * s;
    ctx.drawImage(img, 0, 0, f.width, f.height, (W - w) / 2, (H - h) / 2, w, h);
    return;
  }
  // Cheap blur: draw tiny, then scale up smoothly (a CSS blur filter is too slow per frame).
  if (!blurCanvas) {
    blurCanvas =
      typeof OffscreenCanvas !== "undefined" ? new OffscreenCanvas(27, 48) : Object.assign(document.createElement("canvas"), { width: 27, height: 48 });
  }
  const b = blurCanvas.getContext("2d") as CanvasRenderingContext2D | null;
  if (b) {
    const s = Math.max(27 / f.width, 48 / f.height);
    b.drawImage(img, (f.width - 27 / s) / 2, (f.height - 48 / s) / 2, 27 / s, 48 / s, 0, 0, 27, 48);
    ctx.save();
    ctx.imageSmoothingEnabled = true;
    ctx.imageSmoothingQuality = "high";
    ctx.drawImage(blurCanvas as CanvasImageSource, 0, 0, W, H);
    ctx.fillStyle = "rgba(0,0,0,0.35)";
    ctx.fillRect(0, 0, W, H);
    ctx.restore();
  }
  // Whole frame, as wide as the screen, centred in the clear middle area.
  const scale = Math.min(W / f.width, (H * 0.62) / f.height);
  const w = f.width * scale;
  const h = f.height * scale;
  const mid = H * REEL_SAFE.top + (H * (1 - REEL_SAFE.bottom - REEL_SAFE.top)) / 2;
  const y = Math.max(0, Math.min(H - h, mid - h / 2));
  ctx.save();
  ctx.shadowColor = "rgba(0,0,0,0.45)";
  ctx.shadowBlur = 30;
  ctx.drawImage(img, 0, 0, f.width, f.height, (W - w) / 2, y, w, h);
  ctx.restore();
}

/** Project, price, place and RERA, laid upwards from the bottom safe line. */
function reelLowerThird(ctx: CanvasRenderingContext2D, t: AdText, p: Palette, maxW: number) {
  const bottom = Math.round(H * (1 - REEL_SAFE.bottom)) - 16;
  const acc = lightAccent(p);
  setFont(ctx, 600, 36);
  const headLines = t.headline ? Math.min(2, Math.ceil(ctx.measureText(t.headline).width / maxW)) : 0;
  const blockH =
    (t.project ? 112 : 0) + (headLines ? headLines * 46 + 14 : 0) + (t.price ? 72 : 0) + (t.location ? 48 : 0) + (t.rera ? 34 : 0);
  let y = bottom - blockH;
  shade(ctx, Math.max(0, y - 260), H, 0, 0.82);
  if (text(ctx, t.project, PAD, y, { size: 96, weight: 800, family: "display", color: "#ffffff", maxW, shadow: true })) y += 112;
  const hh = para(ctx, t.headline, PAD, y, { size: 36, weight: 600, color: "#ffffff", maxW, lines: 2, shadow: true });
  if (hh) y += hh + 14;
  if (text(ctx, t.price, PAD, y, { size: 56, weight: 800, color: acc, maxW, shadow: true })) y += 72;
  y += locationLine(ctx, t.location, PAD, y, { size: 34, weight: 600, color: "#ffffff", maxW, shadow: true });
  text(ctx, t.rera, PAD, y + 4, { size: 22, weight: 500, color: "rgba(255,255,255,0.85)", maxW, shadow: true });
}

/** Developer and unit at the top, under Meta's header. */
function reelTop(ctx: CanvasRenderingContext2D, t: AdText, p: Palette, maxW: number) {
  shade(ctx, 0, H * REEL_SAFE.top + 300, 0.55, 0);
  const acc = lightAccent(p);
  let y = Math.round(H * REEL_SAFE.top) + 10;
  if (brandRow(ctx, PAD, y, { h: 60, size: 30, color: "#ffffff", maxW, shadow: true })) y += 80;
  if (text(ctx, t.developer.replace(/^by /, "").toUpperCase(), PAD, y, { size: 26, weight: 700, color: "#ffffff", maxW, track: 4, shadow: true })) y += 50;
  const ph = pill(ctx, t.unit, PAD, y, { size: 32, bg: acc, fg: readableOn(p.accentText, acc), maxW });
  if (t.offer) pill(ctx, t.offer, PAD, y + (ph ? ph + 16 : 0), { size: 28, bg: "#ffffff", fg: "#111111", maxW });
}

/** Closing card: everything a buyer needs, then the button, all inside the safe area. */
function reelEndCard(ctx: CanvasRenderingContext2D, t: AdText, p: Palette, maxW: number) {
  ctx.fillStyle = "rgba(0,0,0,0.55)";
  ctx.fillRect(0, 0, W, H);
  const top = Math.round(H * REEL_SAFE.top) + 20;
  const bottom = Math.round(H * (1 - REEL_SAFE.bottom)) - 10;
  // Palette panel behind the text.
  ctx.save();
  ctx.globalAlpha = 0.92;
  ctx.fillStyle = p.band;
  roundRect(ctx, PAD - 24, top, W - (PAD - 24) * 2, bottom - top, 36);
  ctx.fill();
  ctx.restore();
  const ink = inkOn(p, p.band);
  const cx = W / 2;
  const inner = maxW - 40;
  let y = top + (B ? 44 : 60);
  if (brandRow(ctx, cx, y, { h: 76, size: 34, color: ink.title, maxW: inner, align: "center" })) y += 100;
  if (text(ctx, t.developer.replace(/^by /, "").toUpperCase(), cx, y, { size: 26, weight: 700, color: ink.muted, maxW: inner, align: "center", track: 4 })) y += 56;
  if (text(ctx, t.project, cx, y, { size: 104, weight: 800, family: "display", color: ink.title, maxW: inner, align: "center" })) y += 128;
  const hh = para(ctx, t.headline, cx, y, { size: 38, weight: 600, color: ink.body, maxW: inner, lines: 2, align: "center" });
  if (hh) y += hh + 22;
  rule(ctx, cx, y, 120, ink.accent, "center");
  y += 34;
  if (text(ctx, t.price, cx, y, { size: 60, weight: 800, color: ink.accent, maxW: inner, align: "center" })) y += 84;
  y += locationLine(ctx, t.location, cx, y, { size: 34, weight: 600, color: ink.body, maxW: inner, align: "center" });
  y += 8;
  y += featureRow(ctx, t.highlights, cx, y, inner, 30, ink.body, ink.accent, "center");
  const reraH = t.rera ? 40 : 0;
  const btnY = Math.min(y + 30, bottom - 110 - reraH);
  button(ctx, t.cta, cx, btnY, { size: 36, bg: ink.button, fg: ink.buttonText, maxW: inner, align: "center" });
  text(ctx, t.rera, cx, bottom - 30 - reraH / 2, { size: 22, weight: 500, color: ink.muted, maxW: inner, align: "center" });
}

/**
 * Draws one 1080×1920 Reel frame: the video frame, the project details at the top and bottom,
 * and a closing call-to-action card for the last {@link REEL_END_SEC} seconds. `tSec` is the time
 * from the start of the Reel; text fades in over the first half second.
 */
export function drawReelFrame(
  ctx: CanvasRenderingContext2D,
  frame: ReelSource | null,
  t: AdText,
  design: AdDesign,
  tSec: number,
  totalSec: number,
  photoPalette?: Palette | null,
  fonts?: AdFonts,
  brand?: AdBrand | null,
) {
  H = STORY_HEIGHT;
  setBrand(brand);
  try {
    F = fonts || FALLBACK_FONTS;
    const p = paletteOf(design.palette, photoPalette);
    ctx.save();
    ctx.textBaseline = "top";
    ctx.textAlign = "left";
    reelBackground(ctx, frame, p);
    // Meta's like/comment buttons sit on the right edge.
    const maxW = W - PAD * 2 - Math.round(W * REEL_SAFE.side);
    const endAt = totalSec - REEL_END_SEC;
    const showEnd = totalSec >= REEL_END_MIN_CLIP && tSec >= endAt;
    if (showEnd) {
      ctx.globalAlpha = Math.min(1, (tSec - endAt) / 0.4);
      reelEndCard(ctx, t, p, maxW);
    } else {
      ctx.globalAlpha = Math.min(1, Math.max(0, tSec) / 0.5);
      reelTop(ctx, t, p, maxW);
      reelLowerThird(ctx, t, p, maxW);
    }
    ctx.restore();
  } finally {
    H = AD_HEIGHT;
    setBrand(null);
  }
}
