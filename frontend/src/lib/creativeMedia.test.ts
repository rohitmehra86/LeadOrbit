import { afterEach, describe, expect, it, vi } from "vitest";
import {
  defaultCreativeChoice,
  uploadCreativeMediaDirect,
  formatBytes,
  formatDuration,
  mediaWarnings,
  parseCreativeChoice,
  previewObjectFit,
  suggestPlacement,
  validateFileBasic,
  validateProbed,
} from "./creativeMedia";

const MB = 1024 * 1024;

describe("validateFileBasic", () => {
  it("accepts any photo format we can convert, up to 40 MB before conversion", () => {
    expect(validateFileBasic({ name: "a.jpg", type: "image/jpeg", size: 2 * MB }, "image")).toBeNull();
    expect(validateFileBasic({ name: "a.png", type: "image/png", size: 15 * MB }, "image")).toBeNull();
    expect(validateFileBasic({ name: "a.webp", type: "image/webp", size: MB }, "image")).toBeNull();
    expect(validateFileBasic({ name: "IMG_1.HEIC", type: "", size: 3 * MB }, "image")).toBeNull();
    expect(validateFileBasic({ name: "big.jpg", type: "image/jpeg", size: 30 * MB }, "image")).toBeNull();
  });

  it("rejects non-photos, oversize and empty files", () => {
    expect(validateFileBasic({ name: "a.jpg", type: "image/jpeg", size: 41 * MB }, "image")).toMatch(/40 MB/);
    expect(validateFileBasic({ name: "a.mp4", type: "video/mp4", size: MB }, "image")).toMatch(/Upload a photo/);
    expect(validateFileBasic({ name: "brochure.pdf", type: "application/pdf", size: MB }, "image")).toMatch(
      /Upload a photo/,
    );
    expect(validateFileBasic({ name: "a.jpg", type: "image/jpeg", size: 0 }, "image")).toMatch(/empty/);
  });

  it("accepts MP4 and iPhone MOV videos up to 50 MB and infers type from extension", () => {
    expect(validateFileBasic({ name: "tour.mp4", type: "video/mp4", size: 50 * MB }, "video")).toBeNull();
    expect(validateFileBasic({ name: "tour.MP4", type: "", size: 10 * MB }, "video")).toBeNull();
    expect(validateFileBasic({ name: "IMG_0001.MOV", type: "video/quicktime", size: 40 * MB }, "video")).toBeNull();
    expect(validateFileBasic({ name: "reel.mov", type: "", size: MB }, "video")).toBeNull();
    expect(validateFileBasic({ name: "tour.mp4", type: "video/mp4", size: 51 * MB }, "video")).toMatch(/50 MB/);
  });

  it("rejects other video formats", () => {
    expect(validateFileBasic({ name: "tour.avi", type: "video/x-msvideo", size: MB }, "video")).toMatch(/MP4 or MOV/);
    expect(validateFileBasic({ name: "tour.webm", type: "video/webm", size: MB }, "video")).toMatch(/MP4 or MOV/);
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

describe("previewObjectFit", () => {
  it("keeps a vertical video fully visible in the phone frame", () => {
    expect(previewObjectFit("video")).toBe("contain");
    expect(previewObjectFit("image")).toBe("cover");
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
  it("keeps the Reels-only choice and defaults to everywhere", () => {
    expect(defaultCreativeChoice().placementMode).toBe("all");
    expect(parseCreativeChoice({ placementMode: "reels" }).placementMode).toBe("reels");
    expect(parseCreativeChoice({ placementMode: "tv" }).placementMode).toBe("all");
  });

  it("starts new campaigns on Make my ad image, but keeps saved uploads as uploads", () => {
    expect(defaultCreativeChoice().mode).toBe("template");
    expect(parseCreativeChoice({ mode: "upload" }).mode).toBe("upload");
    expect(parseCreativeChoice({ mode: "ai" }).mode).toBe("upload");
    expect(parseCreativeChoice({ mode: "template", imageText: { headline: "Hi" } })).toMatchObject({
      mode: "template",
      imageText: { headline: "Hi" },
    });
  });

  it("defaults for missing or legacy draft data", () => {
    expect(parseCreativeChoice(undefined)).toEqual(defaultCreativeChoice());
    expect(parseCreativeChoice({ tone: "premium" })).toEqual(defaultCreativeChoice());
  });

  it("restores a saved upload and drops malformed media", () => {
    const restored = parseCreativeChoice({
      mode: "upload",
      mediaKind: "image",
      placement: "story_9_16",
      media: {
        kind: "video",
        mediaId: "m1",
        contentType: "video/mp4",
        fileName: "t.mp4",
        sizeBytes: 5,
        thumbnailId: "t1",
        studioAssetId: "studio-42",
      },
    });
    expect(restored.mediaKind).toBe("video");
    expect(restored.placement).toBe("story_9_16");
    expect(restored.media?.thumbnailId).toBe("t1");
    expect(restored.media?.studioAssetId).toBe("studio-42");

    const bad = parseCreativeChoice({ placement: "billboard", media: { kind: "gif", mediaId: "x" } });
    expect(bad.media).toBeNull();
    expect(bad.placement).toBe("feed_4_5");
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

describe("uploadCreativeMediaDirect", () => {
  type Sent = { method: string; url: string; headers: Record<string, string>; body: unknown };
  const sent: Sent[] = [];

  class FakeXhr {
    status = 200;
    responseText = "";
    timeout = 0;
    upload: { onprogress?: (e: { lengthComputable: boolean; loaded: number; total: number }) => void } = {};
    onload?: () => void;
    onerror?: () => void;
    ontimeout?: () => void;
    onabort?: () => void;
    private req: Sent = { method: "", url: "", headers: {}, body: null };
    open(method: string, url: string) {
      this.req = { method, url, headers: {}, body: null };
    }
    setRequestHeader(k: string, v: string) {
      this.req.headers[k] = v;
    }
    abort() {}
    send(body: unknown) {
      this.req.body = body;
      sent.push(this.req);
      this.upload.onprogress?.({ lengthComputable: true, loaded: 5, total: 10 });
      this.onload?.();
    }
  }

  afterEach(() => {
    sent.length = 0;
    vi.unstubAllGlobals();
  });

  function json(status: number, body: unknown) {
    return Promise.resolve(new Response(JSON.stringify(body), { status }));
  }

  it("uploads videos straight to storage, then completes with the ticket", async () => {
    const fetchMock = vi.fn((url: string, init: RequestInit) => {
      sent.push({ method: "POST", url, headers: {}, body: JSON.parse(String(init.body)) });
      return url.endsWith("/complete")
        ? json(200, { id: "v1", kind: "video", contentType: "video/quicktime", sizeBytes: 3, fileName: "IMG.mov", url: "https://cdn/v1" })
        : json(200, { uploadUrl: "https://p.supabase.co/storage/v1/object/upload/sign/b/x?token=t", contentType: "video/quicktime", ticket: "tk" });
    });
    vi.stubGlobal("fetch", fetchMock);
    vi.stubGlobal("XMLHttpRequest", FakeXhr);
    const progress: number[] = [];
    const file = new Blob(["abc"], { type: "" });

    const up = await uploadCreativeMediaDirect({
      orgId: "o1",
      token: "jwt",
      file,
      fileName: "IMG.MOV",
      kind: "video",
      propertyId: "p1",
      onProgress: (f) => progress.push(f),
    });

    expect(up.id).toBe("v1");
    expect(sent[0].url).toMatch(/\/api\/v1\/orgs\/o1\/creative-media\/direct-uploads$/);
    expect(sent[0].body).toEqual({ kind: "video", fileName: "IMG.MOV", contentType: "video/quicktime", sizeBytes: 3, propertyId: "p1" });
    expect(sent[1]).toMatchObject({ method: "PUT", url: "https://p.supabase.co/storage/v1/object/upload/sign/b/x?token=t" });
    expect(sent[1].headers["Content-Type"]).toBe("video/quicktime");
    expect(sent[1].body).toBe(file);
    expect(sent[2].body).toEqual({ ticket: "tk" });
    expect(progress).toEqual([0.5]);
  });

  it("falls back to the regular upload when the server has no storage (409)", async () => {
    vi.stubGlobal("fetch", vi.fn(() => json(409, { detail: "Direct upload needs Supabase Storage" })));
    class MultipartXhr extends FakeXhr {
      responseText = JSON.stringify({ id: "v2", kind: "video", url: "/api/v1/public/media/v2?exp=1&sig=s" });
    }
    vi.stubGlobal("XMLHttpRequest", MultipartXhr);
    const up = await uploadCreativeMediaDirect({ orgId: "o1", token: "jwt", file: new Blob(["a"]), fileName: "a.mp4", kind: "video" });
    expect(up.id).toBe("v2");
    expect(sent[0].method).toBe("POST");
    expect(sent[0].url).toMatch(/\/creative-media$/);
    expect(sent[0].body).toBeInstanceOf(FormData);
  });

  it("surfaces storage size rejections in plain words", async () => {
    vi.stubGlobal("fetch", vi.fn(() => json(200, { uploadUrl: "https://s/x", contentType: "video/mp4", ticket: "t" })));
    class TooBig extends FakeXhr {
      status = 400;
      responseText = '{"statusCode":"413","message":"The object exceeded the maximum allowed size"}';
    }
    vi.stubGlobal("XMLHttpRequest", TooBig);
    await expect(
      uploadCreativeMediaDirect({ orgId: "o1", token: "jwt", file: new Blob(["a"]), fileName: "a.mp4", kind: "video" }),
    ).rejects.toMatchObject({ message: expect.stringMatching(/larger than storage allows/) });
  });
});

describe("parseCreativeChoice with several designs", () => {
  const media = { kind: "image", mediaId: "m1", contentType: "image/jpeg", fileName: "a.jpg", sizeBytes: 1 };

  it("keeps clean design and Stories ids", () => {
    const c = parseCreativeChoice({ mode: "template", media: { ...media, alternateIds: ["m2", "m3"], storyIds: ["s1", "", "s3"] } });
    expect(c.media?.alternateIds).toEqual(["m2", "m3"]);
    expect(c.media?.storyIds).toEqual(["s1", "", "s3"]);
  });

  it("drops bad ids and caps the lists", () => {
    const c = parseCreativeChoice({
      mode: "template",
      media: { ...media, alternateIds: ["m2", "bad id!", 7, "m4", "m5"], storyIds: ["../x", "", ""] },
    });
    expect(c.media?.alternateIds).toEqual(["m2"]);
    expect(c.media?.storyIds).toBeUndefined();
  });
});
