import { describe, expect, it } from "vitest";
import { META_REELS, blockingReelsIssues, isNineBySixteen, reelsIssues } from "./metaReels";

const texts = (xs: { text: string }[]) => xs.map((x) => x.text);

describe("Meta Reels specs", () => {
  it("matches Meta's Ads Guide numbers", () => {
    expect(META_REELS.safeZone).toEqual({ top: 0.14, bottom: 0.35, side: 0.06 });
    expect(META_REELS.primaryTextChars).toBe(44);
    expect(META_REELS.video.maxSec).toBe(900);
    expect(META_REELS.recommended).toEqual({ width: 1440, height: 2560 });
  });

  it("accepts 9:16 within Meta's 1% tolerance only", () => {
    expect(isNineBySixteen(1080, 1920)).toBe(true);
    expect(isNineBySixteen(1440, 2560)).toBe(true);
    expect(isNineBySixteen(720, 1280)).toBe(true);
    expect(isNineBySixteen(1088, 1920)).toBe(true); // 0.7% off
    expect(isNineBySixteen(1080, 2340)).toBe(false); // phone screen recording (9:19.5)
    expect(isNineBySixteen(1080, 1350)).toBe(false); // 4:5
    expect(isNineBySixteen(undefined, 1920)).toBe(false);
  });
});

describe("reelsIssues — Reels only (Meta rules are required)", () => {
  it("passes a proper 1080×1920 reel", () => {
    expect(reelsIssues({ kind: "video", width: 1080, height: 1920, durationSec: 30 }, "reels", "2 & 3 BHK in Zirakpur")).toEqual([]);
  });

  it("blocks non-9:16 videos", () => {
    const issues = reelsIssues({ kind: "video", width: 1920, height: 1080, durationSec: 20 }, "reels");
    expect(blockingReelsIssues(issues).map((i) => i.text)).toEqual([
      "Reels need a 9:16 vertical video (e.g. 1080×1920). This one is 1920×1080.",
    ]);
    expect(blockingReelsIssues(reelsIssues({ kind: "video", width: 1080, height: 2340 }, "reels"))).toHaveLength(1);
  });

  it("applies Meta's minimum width: 250 px under 30 s, 500 px from 30 s", () => {
    expect(blockingReelsIssues(reelsIssues({ kind: "video", width: 270, height: 480, durationSec: 20 }, "reels"))).toEqual([]);
    expect(texts(blockingReelsIssues(reelsIssues({ kind: "video", width: 270, height: 480, durationSec: 45 }, "reels")))).toEqual([
      "Meta needs Reels videos of 30 seconds or longer to be at least 500px wide. This one is 270px.",
    ]);
    expect(texts(blockingReelsIssues(reelsIssues({ kind: "video", width: 234, height: 416, durationSec: 10 }, "reels")))).toEqual([
      "Meta needs Reels videos to be at least 250px wide. This one is 234px.",
    ]);
  });

  it("blocks videos over 15 minutes", () => {
    expect(texts(blockingReelsIssues(reelsIssues({ kind: "video", width: 1080, height: 1920, durationSec: 901 }, "reels")))).toEqual([
      "Reels ads can be at most 15 minutes. Trim the video.",
    ]);
  });

  it("warns (not blocks) on soft resolution, long captions and unreadable files", () => {
    const soft = reelsIssues({ kind: "video", width: 720, height: 1280, durationSec: 20 }, "reels", "x".repeat(60));
    expect(blockingReelsIssues(soft)).toEqual([]);
    expect(texts(soft)).toEqual([
      "720px wide will look soft full-screen. Meta recommends 1440×2560 (1080×1920 works well).",
      'Reels show the first 44 characters of your text, then "…more". Put the key point first.',
    ]);
    const unknown = reelsIssues({ kind: "video" }, "reels");
    expect(unknown).toHaveLength(1);
    expect(unknown[0].level).toBe("warn");
  });
});

describe("reelsIssues — Everywhere (advice only)", () => {
  it("never blocks, and stays quiet for feed-shaped files", () => {
    expect(reelsIssues({ kind: "video", width: 1920, height: 1080, durationSec: 20 }, "all")).toEqual([]);
    expect(reelsIssues({ kind: "image", width: 1080, height: 1350 }, "all")).toEqual([]);
    expect(reelsIssues({ kind: "image", width: 1080, height: 1080 }, "all")).toEqual([]);
  });

  it("warns when a tall file won't fit Reels exactly", () => {
    const tall = reelsIssues({ kind: "image", width: 1080, height: 2340 }, "all");
    expect(blockingReelsIssues(tall)).toEqual([]);
    expect(texts(tall)).toEqual(["This file is 1080×2340, not 9:16, so Meta may crop it in Reels. 1080×1920 fits exactly."]);
    expect(texts(reelsIssues({ kind: "video", width: 1080, height: 1920, durationSec: 1000 }, "all"))).toEqual([
      "Longer than 15 minutes, so it can't run in Reels (feeds only).",
    ]);
  });
});
