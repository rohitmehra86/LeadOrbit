import { describe, expect, it } from "vitest";
import { resolveWorkspacePath, safeRedirect } from "./safeRedirect";

describe("safeRedirect — strict same-origin open-redirect protection", () => {
  it("allows clean same-origin application paths with query strings and hashes", () => {
    expect(safeRedirect("/app/org-123/dashboard")).toBe("/app/org-123/dashboard");
    expect(safeRedirect("/app/org-123/team?tab=invites#pending")).toBe(
      "/app/org-123/team?tab=invites#pending",
    );
    expect(safeRedirect("/accept-invite?token=abc123")).toBe("/accept-invite?token=abc123");
    expect(safeRedirect("/onboarding")).toBe("/onboarding");
  });

  it("rejects absolute external URLs, protocol-relative URLs, and scheme injections", () => {
    expect(safeRedirect("https://evil.example/app")).toBe("/onboarding");
    expect(safeRedirect("http://evil.example")).toBe("/onboarding");
    expect(safeRedirect("//evil.example/path")).toBe("/onboarding");
    expect(safeRedirect("javascript:alert(1)")).toBe("/onboarding");
    expect(safeRedirect("data:text/html,<script>alert(1)</script>")).toBe("/onboarding");
  });

  it("rejects backslash tricks, encoded traversal tricks, and control characters", () => {
    expect(safeRedirect("/\\evil.example")).toBe("/onboarding");
    expect(safeRedirect("\\/evil.example")).toBe("/onboarding");
    expect(safeRedirect("/app/org\r\nSet-Cookie: a=1")).toBe("/onboarding");
    expect(safeRedirect("/app/org\u0000/dashboard")).toBe("/onboarding");
    expect(safeRedirect("   ")).toBe("/onboarding");
    expect(safeRedirect(null)).toBe("/onboarding");
    expect(safeRedirect(undefined)).toBe("/onboarding");
  });

  it("rejects auth redirect loops", () => {
    expect(safeRedirect("/login")).toBe("/onboarding");
    expect(safeRedirect("/login?next=/app/org/dashboard")).toBe("/onboarding");
    expect(safeRedirect("/signup")).toBe("/onboarding");
    expect(safeRedirect("/register")).toBe("/onboarding");
    expect(safeRedirect("/logout")).toBe("/onboarding");
  });

  it("honors custom fallback when input is rejected", () => {
    expect(safeRedirect("https://evil.example", "/app/org-1/dashboard")).toBe(
      "/app/org-1/dashboard",
    );
    expect(safeRedirect("//evil.example", "")).toBe("");
  });
});

describe("resolveWorkspacePath — base-URL and login destination resolution", () => {
  const orgs = [
    { orgId: "org-alpha" },
    { orgId: "org-beta" },
  ];

  it("routes to preferred org dashboard when valid", () => {
    expect(resolveWorkspacePath(orgs, "org-beta")).toBe("/app/org-beta/dashboard");
  });

  it("falls back to first valid org when stored preferred org is stale or removed", () => {
    expect(resolveWorkspacePath(orgs, "org-deleted")).toBe("/app/org-alpha/dashboard");
    expect(resolveWorkspacePath(orgs, null)).toBe("/app/org-alpha/dashboard");
  });

  it("routes to /onboarding when the user belongs to no organizations", () => {
    expect(resolveWorkspacePath([], "org-alpha")).toBe("/onboarding");
    expect(resolveWorkspacePath([], null)).toBe("/onboarding");
  });
});
