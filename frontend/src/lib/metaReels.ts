/**
 * Meta's ad specs for the Reels placement, from the official Ads Guide
 * (facebook.com/business/ads-guide → Instagram Reels, video and image; checked Dec 2026).
 * Reels-only ads run on Facebook and Instagram Reels, so the Instagram rules apply to both
 * (Meta's Facebook Reels guide pages were unavailable).
 *
 * "Reels only" ads must meet these (Publish is blocked otherwise). "Everywhere" ads only get
 * advice: Meta still runs them in feeds and Stories if they miss a Reels rule.
 */
import type { CreativeMedia, PlacementMode } from "@/lib/creativeMedia";

export const META_REELS = {
  /** 9:16, with Meta's 1% aspect-ratio tolerance. */
  ratio: 9 / 16,
  ratioTolerance: 0.01,
  recommended: { width: 1440, height: 2560 },
  /** Below this width a Reel looks soft on phones (1080×1920 is the common export). */
  sharpWidth: 1080,
  video: {
    types: ["video/mp4", "video/quicktime"],
    maxSec: 15 * 60,
    /** Minimum width: 250 px under 30 s, 500 px from 30 s. */
    minWidthShort: 250,
    minWidthLong: 500,
    longFromSec: 30,
    maxBytes: 4 * 1024 * 1024 * 1024,
  },
  image: {
    types: ["image/jpeg", "image/png"],
    minWidth: 500,
    maxBytes: 30 * 1024 * 1024,
  },
  /** Keep text and logos out of these edges: Meta's profile, caption and buttons cover them. */
  safeZone: { top: 0.14, bottom: 0.35, side: 0.06 },
  /** Characters of primary text shown before "…more". */
  primaryTextChars: 44,
} as const;

/** Content Meta says Reels ads must not contain (we can't detect these, so we tell the user). */
export const REELS_CONTENT_RULES = [
  "Use original or royalty-free audio (Meta's Sound Collection). Licensed music isn't allowed.",
  "No face or camera effects, GIF stickers or product tags.",
];

export type ReelsIssue = { level: "block" | "warn"; text: string };

/** True when width:height is 9:16 within Meta's 1% tolerance. */
export function isNineBySixteen(width?: number, height?: number): boolean {
  if (!width || !height) return false;
  return Math.abs(width / height - META_REELS.ratio) / META_REELS.ratio <= META_REELS.ratioTolerance;
}

/**
 * Checks a file against Meta's Reels rules. With mode "reels" the hard rules are blocking;
 * with "all" they are warnings that the ad won't fit Reels.
 */
export function reelsIssues(
  m: Pick<CreativeMedia, "kind" | "width" | "height" | "durationSec">,
  mode: PlacementMode,
  primaryText = "",
): ReelsIssue[] {
  const reels = mode === "reels";
  const level: ReelsIssue["level"] = reels ? "block" : "warn";
  const out: ReelsIssue[] = [];
  const w = m.width || 0;
  const h = m.height || 0;
  const sec = m.durationSec || 0;
  const minWidth =
    m.kind === "image"
      ? META_REELS.image.minWidth
      : sec >= META_REELS.video.longFromSec
        ? META_REELS.video.minWidthLong
        : META_REELS.video.minWidthShort;

  if (!w || !h) {
    if (reels) {
      out.push({
        level: "warn",
        text: "We couldn't read this video's size in your browser. Make sure it's 9:16 (e.g. 1080×1920), or Meta may reject it for Reels.",
      });
    }
    return out;
  }

  // Everywhere mode: only mention Reels for tall files (meant for Reels/Stories), not 4:5 or square.
  if (!reels && w / h >= 0.7) return out;

  if (!isNineBySixteen(w, h)) {
    out.push({
      level,
      text: reels
        ? `Reels need a 9:16 vertical ${m.kind === "image" ? "image" : "video"} (e.g. 1080×1920). This one is ${w}×${h}.`
        : `This file is ${w}×${h}, not 9:16, so Meta may crop it in Reels. 1080×1920 fits exactly.`,
    });
  }
  if (w < minWidth) {
    out.push({
      level,
      text:
        m.kind === "video" && sec >= META_REELS.video.longFromSec
          ? `Meta needs Reels videos of 30 seconds or longer to be at least ${minWidth}px wide. This one is ${w}px.`
          : `Meta needs Reels ${m.kind === "image" ? "images" : "videos"} to be at least ${minWidth}px wide. This one is ${w}px.`,
    });
  } else if (reels && w < META_REELS.sharpWidth) {
    out.push({
      level: "warn",
      text: `${w}px wide will look soft full-screen. Meta recommends ${META_REELS.recommended.width}×${META_REELS.recommended.height} (1080×1920 works well).`,
    });
  }
  if (m.kind === "video" && sec > META_REELS.video.maxSec) {
    out.push({
      level,
      text: reels
        ? "Reels ads can be at most 15 minutes. Trim the video."
        : "Longer than 15 minutes, so it can't run in Reels (feeds only).",
    });
  }
  if (reels && primaryText.trim().length > META_REELS.primaryTextChars) {
    out.push({
      level: "warn",
      text: `Reels show the first ${META_REELS.primaryTextChars} characters of your text, then "…more". Put the key point first.`,
    });
  }
  return out;
}

export function blockingReelsIssues(issues: ReelsIssue[]): ReelsIssue[] {
  return issues.filter((i) => i.level === "block");
}
