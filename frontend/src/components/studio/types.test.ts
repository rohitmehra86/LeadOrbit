import { describe, expect, it } from "vitest";
import { isRawVideoResult } from "./types";

describe("isRawVideoResult", () => {
  it("detects videoKind raw and compose skipped markers", () => {
    expect(isRawVideoResult('{"videoKind":"raw","url":"https://x"}')).toBe(true);
    expect(isRawVideoResult('{"compose":"skipped","composeSkipped":"AI_VIDEO_COMPOSE_ENABLED=false"}')).toBe(
      true,
    );
    expect(isRawVideoResult('{"videoKind":"composed","phase":"completed"}')).toBe(false);
    expect(isRawVideoResult(null)).toBe(false);
    expect(isRawVideoResult("{")).toBe(false);
  });
});
