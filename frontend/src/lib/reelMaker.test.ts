import { describe, expect, it } from "vitest";
import { fillsReel, reelFrameFit } from "./adImage";
import {
  REEL_MAX_SEC,
  REEL_TARGET_BYTES,
  looksLikeVideo,
  planTrim,
  reelProblemText,
  reelVideoBitrate,
} from "./reelMaker";
import { VIDEO_MAX_BYTES } from "./creativeMedia";

describe("planTrim", () => {
  it("takes the chosen part of a long video", () => {
    expect(planTrim(120, 10, 30)).toEqual({ start: 10, end: 40, length: 30 });
  });

  it("never runs past the end or beyond 60 seconds", () => {
    expect(planTrim(40, 30, 30)).toEqual({ start: 10, end: 40, length: 30 });
    expect(planTrim(300, 0, 90).length).toBe(REEL_MAX_SEC);
  });

  it("uses the whole clip when it is short", () => {
    expect(planTrim(3.2, 1, 30)).toEqual({ start: 0, end: 3.2, length: 3.2 });
    expect(planTrim(12, 0, 2).length).toBe(5);
  });
});

describe("reelVideoBitrate", () => {
  it("keeps every allowed length under the 50 MB upload limit", () => {
    expect(REEL_TARGET_BYTES).toBeLessThan(VIDEO_MAX_BYTES);
    for (const sec of [5, 15, 30, 45, 60]) {
      const bytes = ((reelVideoBitrate(sec, true) + 128_000) * sec) / 8;
      expect(bytes).toBeLessThan(REEL_TARGET_BYTES);
    }
  });

  it("caps short clips at a sharp but sensible bitrate", () => {
    expect(reelVideoBitrate(10, false)).toBe(8_000_000);
    expect(reelVideoBitrate(60, true)).toBeGreaterThan(4_000_000);
  });
});

describe("video files", () => {
  it("recognises phone videos by type or extension", () => {
    expect(looksLikeVideo({ type: "video/quicktime", name: "IMG_1234.MOV" })).toBe(true);
    expect(looksLikeVideo({ type: "", name: "walkthrough.mp4" })).toBe(true);
    expect(looksLikeVideo({ type: "image/jpeg", name: "a.jpg" })).toBe(false);
  });

  it("explains problems in plain words", () => {
    expect(reelProblemText("undecodable_source_codec")).toMatch(/WhatsApp/);
    expect(reelProblemText("no_encoder")).toMatch(/Chrome or Edge/);
    expect(reelProblemText("anything")).toMatch(/couldn't make the Reel/);
  });

  it("fills the screen only for (nearly) 9:16 video", () => {
    expect(fillsReel(1080, 1920)).toBe(true);
    expect(fillsReel(720, 1280)).toBe(true);
    expect(fillsReel(1920, 1080)).toBe(false);
    expect(fillsReel(1080, 1080)).toBe(false);
    expect(fillsReel(0, 0)).toBe(false);
  });

  it("shows a vertical 4:5 video whole, and keeps the soft background for wide clips", () => {
    expect(reelFrameFit(1080, 1920)).toBe("cover");
    expect(reelFrameFit(1080, 1350)).toBe("contain");
    expect(reelFrameFit(1080, 1440)).toBe("contain");
    expect(reelFrameFit(1920, 1080)).toBe("blur");
    expect(reelFrameFit(1080, 1080)).toBe("blur");
  });
});
