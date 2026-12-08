import { describe, expect, it } from "vitest";
import {
  defaultCreativeChoice,
  formatBytes,
  formatDuration,
  mediaWarnings,
  parseCreativeChoice,
  suggestPlacement,
  validateFileBasic,
  validateProbed,
} from "./creativeMedia";

const MB = 1024 * 1024;

describe("validateFileBasic", () => {
  it("accepts JPG/PNG images within 15 MB", () => {
    expect(validateFileBasic({ name: "a.jpg", type: "image/jpeg", size: 2 * MB }, "image")).toBeNull();
    expect(validateFileBasic({ name: "a.png", type: "image/png", size: 15 * MB }, "image")).toBeNull();
  });

  it("rejects wrong types, oversize and empty files", () => {
    expect(validateFileBasic({ name: "a.webp", type: "image/webp", size: MB }, "image")).toMatch(/JPG or PNG/);
    expect(validateFileBasic({ name: "a.jpg", type: "image/jpeg", size: 16 * MB }, "image")).toMatch(/15 MB/);
    expect(validateFileBasic({ name: "a.mp4", type: "video/mp4", size: MB }, "image")).toMatch(/JPG or PNG/);
    expect(validateFileBasic({ name: "a.jpg", type: "image/jpeg", size: 0 }, "image")).toMatch(/empty/);
  });

  it("accepts MP4 video within 15 MB (matches the storage bucket) and infers type from extension", () => {
    expect(validateFileBasic({ name: "tour.mp4", type: "video/mp4", size: 15 * MB }, "video")).toBeNull();
    expect(validateFileBasic({ name: "tour.MP4", type: "", size: 10 * MB }, "video")).toBeNull();
    expect(validateFileBasic({ name: "tour.mp4", type: "video/mp4", size: 16 * MB }, "video")).toMatch(/15 MB/);
  });

  it("rejects MOV and other video formats with a convert-to-MP4 hint", () => {
    expect(validateFileBasic({ name: "IMG_0001.MOV", type: "video/quicktime", size: MB }, "video")).toMatch(
      /convert to MP4/,
    );
    expect(validateFileBasic({ name: "tour.mov", type: "", size: MB }, "video")).toMatch(/MP4/);
    expect(validateFileBasic({ name: "tour.avi", type: "video/x-msvideo", size: MB }, "video")).toMatch(/MP4/);
  });
});

describe("validateProbed / mediaWarnings", () => {
  it("blocks images under 600px and warns under 1080px", () => {
    expect(validateProbed("image", { width: 500, height: 900 })).toMatch(/600px/);
    expect(validateProbed("image", { width: 800, height: 800 })).toBeNull();
    expect(mediaWarnings({ kind: "image", width: 800, height: 800 }, "feed_1_1")).toEqual([
      expect.stringMatching(/1080px/),
    ]);
    expect(mediaWarnings({ kind: "image", width: 1080, height: 1080 }, "feed_1_1")).toEqual([]);
  });

  it("warns about long videos and aspect mismatch per placement", () => {
    expect(mediaWarnings({ kind: "video", width: 1080, height: 1920, durationSec: 90 }, "story_9_16")).toEqual([
      expect.stringMatching(/1:30/),
    ]);
    expect(mediaWarnings({ kind: "video", width: 1920, height: 1080, durationSec: 20 }, "story_9_16")).toEqual([
      expect.stringMatching(/isn't vertical/),
    ]);
    expect(mediaWarnings({ kind: "image", width: 1080, height: 1350 }, "feed_4_5")).toEqual([]);
  });

  it("treats 1200×628 landscape as a fit for Feed 1.91:1 but a crop for square", () => {
    expect(mediaWarnings({ kind: "image", width: 1200, height: 628 }, "feed_1_91")).toEqual([]);
    expect(mediaWarnings({ kind: "image", width: 1200, height: 628 }, "feed_1_1")).toEqual([
      expect.stringMatching(/crop/),
    ]);
  });
});

describe("suggestPlacement", () => {
  it("picks the frame that matches the file's shape", () => {
    expect(suggestPlacement(1200, 628)).toBe("feed_1_91");
    expect(suggestPlacement(1920, 1080)).toBe("feed_1_91");
    expect(suggestPlacement(1080, 1080)).toBe("feed_1_1");
    expect(suggestPlacement(1080, 1350)).toBe("feed_4_5");
    expect(suggestPlacement(1080, 1920)).toBe("story_9_16");
    expect(suggestPlacement(undefined, undefined)).toBe("feed_1_1");
  });
});

describe("parseCreativeChoice", () => {
  it("defaults for missing or legacy draft data", () => {
    expect(parseCreativeChoice(undefined)).toEqual(defaultCreativeChoice());
    expect(parseCreativeChoice({ tone: "premium" })).toEqual(defaultCreativeChoice());
  });

  it("restores a saved upload and drops malformed media", () => {
    const restored = parseCreativeChoice({
      mode: "upload",
      mediaKind: "image",
      placement: "story_9_16",
      media: { kind: "video", mediaId: "m1", contentType: "video/mp4", fileName: "t.mp4", sizeBytes: 5, thumbnailId: "t1" },
    });
    expect(restored.mediaKind).toBe("video");
    expect(restored.placement).toBe("story_9_16");
    expect(restored.media?.thumbnailId).toBe("t1");

    const bad = parseCreativeChoice({ placement: "billboard", media: { kind: "gif", mediaId: "x" } });
    expect(bad.media).toBeNull();
    expect(bad.placement).toBe("feed_1_1");
  });
});

describe("formatting", () => {
  it("formats sizes and durations", () => {
    expect(formatBytes(512 * 1024)).toBe("512 KB");
    expect(formatBytes(2.5 * MB)).toBe("2.5 MB");
    expect(formatBytes(42 * MB)).toBe("42 MB");
    expect(formatDuration(75)).toBe("1:15");
  });
});
