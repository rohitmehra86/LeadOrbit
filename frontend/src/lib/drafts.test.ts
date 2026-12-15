import { describe, expect, it } from "vitest";
import { isBlankDraft, visibleDrafts } from "./drafts";
import type { DraftSummary } from "./types";

function draft(partial: Partial<DraftSummary> = {}): DraftSummary {
  return {
    id: "d1",
    propertyId: "",
    title: "",
    step: 1,
    status: "draft",
    updatedAt: "2026-12-15T00:00:00Z",
    ...partial,
  };
}

describe("visibleDrafts", () => {
  it("returns empty for null/undefined/empty", () => {
    expect(visibleDrafts(null)).toEqual([]);
    expect(visibleDrafts(undefined)).toEqual([]);
    expect(visibleDrafts([])).toEqual([]);
  });

  it("hides blank untitled step-1 drafts", () => {
    expect(isBlankDraft(draft())).toBe(true);
    expect(isBlankDraft(draft({ title: "Untitled campaign" }))).toBe(true);
    expect(visibleDrafts([draft(), draft({ title: "Untitled" })])).toEqual([]);
  });

  it("keeps drafts with real progress", () => {
    const withProperty = draft({ propertyId: "p1" });
    const withTitle = draft({ title: "Skyline Baner" });
    const pastStep1 = draft({ step: 2 });
    const withMedia = draft({ mediaKind: "image" });
    expect(visibleDrafts([draft(), withProperty, withTitle, pastStep1, withMedia])).toEqual([
      withProperty,
      withTitle,
      pastStep1,
      withMedia,
    ]);
  });
});
