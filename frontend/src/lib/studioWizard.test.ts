import { describe, expect, it } from "vitest";
import {
  applyStudioHandoffToChoice,
  canExportStudioAsset,
  creativeFromStudioExport,
  exportBlockedReason,
  launchCreativePayload,
  mediaKindFromStudio,
  wizardUrlAfterExport,
} from "./studioWizard";

describe("studioWizard export gates", () => {
  it("only allows approved assets through to Wizard", () => {
    expect(canExportStudioAsset("approved")).toBe(true);
    expect(canExportStudioAsset("APPROVED")).toBe(true);
    expect(canExportStudioAsset("draft")).toBe(false);
    expect(canExportStudioAsset("")).toBe(false);
    expect(exportBlockedReason("draft")).toMatch(/Approve/);
    expect(exportBlockedReason("approved")).toBeNull();
  });
});

describe("studioWizard media mapping", () => {
  it("maps presenter_video to video kind", () => {
    expect(mediaKindFromStudio("presenter_video")).toBe("video");
    expect(mediaKindFromStudio("image")).toBe("image");
    expect(mediaKindFromStudio(undefined)).toBe("image");
  });

  it("builds CreativeMedia with studioAssetId provenance", () => {
    const m = creativeFromStudioExport({
      mediaId: "media-1",
      mediaType: "image",
      studioAssetId: "asset-9",
      fileName: "Site hero",
    });
    expect(m.mediaId).toBe("media-1");
    expect(m.studioAssetId).toBe("asset-9");
    expect(m.kind).toBe("image");
    expect(m.fileName).toBe("Site hero");
  });

  it("applies handoff into a CreativeChoice for Wizard step 5", () => {
    const choice = applyStudioHandoffToChoice({
      studioAssetId: "a1",
      mediaId: "m1",
      mediaType: "video",
      propertyId: "p1",
      exportedAt: "2026-12-15T00:00:00Z",
    });
    expect(choice.mode).toBe("upload");
    expect(choice.mediaKind).toBe("video");
    expect(choice.media?.mediaId).toBe("m1");
    expect(choice.media?.studioAssetId).toBe("a1");
  });
});

describe("launchCreativePayload", () => {
  it("prefers exported mediaId and keeps studioAssetId for provenance/fallback", () => {
    expect(launchCreativePayload(null)).toBeUndefined();
    expect(
      launchCreativePayload({
        kind: "image",
        mediaId: "mid",
        contentType: "image/png",
        fileName: "x.png",
        sizeBytes: 1,
        studioAssetId: "sid",
      }),
    ).toEqual({
      mode: "upload",
      mediaType: "image",
      placementMode: "all",
      mediaId: "mid",
      studioAssetId: "sid",
    });
  });

  it("can send studioAssetId alone so the backend imports on launch", () => {
    expect(
      launchCreativePayload({
        kind: "video",
        mediaId: "",
        contentType: "video/mp4",
        fileName: "v.mp4",
        sizeBytes: 0,
        studioAssetId: "only-studio",
      }),
    ).toEqual({
      mode: "upload",
      mediaType: "video",
      placementMode: "all",
      studioAssetId: "only-studio",
    });
    expect(
      launchCreativePayload(
        {
          kind: "video",
          mediaId: "vid",
          contentType: "video/mp4",
          fileName: "v.mp4",
          sizeBytes: 1,
        },
        "reels",
      ),
    ).toEqual({
      mode: "upload",
      mediaType: "video",
      placementMode: "reels",
      mediaId: "vid",
    });
  });
});

describe("wizardUrlAfterExport", () => {
  it("opens a new Wizard editor under the same org", () => {
    expect(wizardUrlAfterExport("org-abc")).toBe("/app/org-abc/wizard?new=1");
  });
});

describe("launchCreativePayload with several designs", () => {
  const base = { kind: "image" as const, mediaId: "m1", contentType: "image/jpeg", fileName: "a.jpg", sizeBytes: 1 };

  it("sends the extra designs and Stories versions", () => {
    const p = launchCreativePayload({ ...base, alternateIds: ["m2", "m3"], storyIds: ["s1", "", "s3"] });
    expect(p?.alternateMediaIds).toEqual(["m2", "m3"]);
    expect(p?.storyMediaIds).toEqual(["s1", "", "s3"]);
  });

  it("leaves them out for a single photo", () => {
    const p = launchCreativePayload(base);
    expect(p).not.toHaveProperty("alternateMediaIds");
    expect(p).not.toHaveProperty("storyMediaIds");
  });
});
