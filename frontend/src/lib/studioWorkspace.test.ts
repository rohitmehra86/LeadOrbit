import { describe, expect, it } from "vitest";
import { parseStudioWorkspace, studioWorkspaceHref } from "./studioWorkspace";

describe("studioWorkspace", () => {
  it("parses valid workspace query values", () => {
    expect(parseStudioWorkspace("library")).toBe("library");
    expect(parseStudioWorkspace("Images")).toBe("images");
  });

  it("rejects unknown workspace values", () => {
    expect(parseStudioWorkspace("unknown")).toBeNull();
    expect(parseStudioWorkspace("")).toBeNull();
    expect(parseStudioWorkspace(null)).toBeNull();
  });

  it("builds a distinct library href", () => {
    expect(studioWorkspaceHref("org-1", "library")).toBe("/app/org-1/studio?ws=library");
  });
});
