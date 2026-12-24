import { describe, expect, it } from "vitest";
import { scorePassword } from "./passwordStrength";
import { safeRedirect } from "./safeRedirect";

describe("password strength", () => {
  it("scores a mixed password as strong", () => {
    expect(scorePassword("LeadOrbit1").score).toBe(4);
  });
});

describe("safe redirect", () => {
  it("rejects open redirects", () => {
    expect(safeRedirect("https://evil.example")).toBe("/onboarding");
    expect(safeRedirect("//evil.example")).toBe("/onboarding");
    expect(safeRedirect("/app/org/dashboard")).toBe("/app/org/dashboard");
  });
});
