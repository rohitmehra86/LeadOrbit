import React from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { beforeEach, describe, expect, it, vi } from "vitest";

const replaceMock = vi.fn();
const authState = {
  token: null as string | null,
  authenticated: false,
  loading: false,
  workspacePath: "/app/org-1/dashboard",
  mfaEnrollmentRequired: false,
  orgId: "org-1" as string | null,
};

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: replaceMock, push: vi.fn() }),
}));

vi.mock("@/lib/auth", () => ({
  useAuth: () => authState,
}));

import {
  RedirectIfAuthenticated,
  resolveAuthenticatedDestination,
} from "./RedirectIfAuthenticated";
import { RequireAuth } from "../RequireAuth";

describe("resolveAuthenticatedDestination", () => {
  it("routes authenticated users to their active org dashboard by default", () => {
    expect(
      resolveAuthenticatedDestination({
        workspacePath: "/app/org-42/dashboard",
        mfaEnrollmentRequired: false,
        orgId: "org-42",
      }),
    ).toBe("/app/org-42/dashboard");
  });

  it("routes users with no orgs to /onboarding", () => {
    expect(
      resolveAuthenticatedDestination({
        workspacePath: "/onboarding",
        mfaEnrollmentRequired: false,
        orgId: null,
      }),
    ).toBe("/onboarding");
  });

  it("honors validated same-origin next paths and blocks open redirects", () => {
    expect(
      resolveAuthenticatedDestination({
        next: "/app/org-42/team",
        workspacePath: "/app/org-42/dashboard",
        mfaEnrollmentRequired: false,
        orgId: "org-42",
      }),
    ).toBe("/app/org-42/team");

    expect(
      resolveAuthenticatedDestination({
        next: "https://evil.example/steal",
        workspacePath: "/app/org-42/dashboard",
        mfaEnrollmentRequired: false,
        orgId: "org-42",
      }),
    ).toBe("/app/org-42/dashboard");

    expect(
      resolveAuthenticatedDestination({
        next: "/\\evil.example",
        workspacePath: "/app/org-42/dashboard",
        mfaEnrollmentRequired: false,
        orgId: "org-42",
      }),
    ).toBe("/app/org-42/dashboard");
  });

  it("enforces MFA enrollment redirect when org policy requires it", () => {
    expect(
      resolveAuthenticatedDestination({
        next: "/app/org-42/team",
        workspacePath: "/app/org-42/dashboard",
        mfaEnrollmentRequired: true,
        orgId: "org-42",
      }),
    ).toBe("/app/org-42/settings/security");
  });
});

describe("RedirectIfAuthenticated — prevents signed-out landing/login flash", () => {
  beforeEach(() => {
    replaceMock.mockReset();
    authState.token = null;
    authState.authenticated = false;
    authState.loading = false;
    authState.workspacePath = "/app/org-1/dashboard";
    authState.mfaEnrollmentRequired = false;
    authState.orgId = "org-1";
  });

  it("renders SessionCheckScreen while checking session so signed-out UI never flashes", () => {
    authState.loading = true;
    const html = renderToStaticMarkup(
      React.createElement(
        RedirectIfAuthenticated,
        null,
        React.createElement("div", null, "Public Landing Page"),
      ),
    );
    expect(html).toContain("Checking session");
    expect(html).not.toContain("Public Landing Page");
  });

  it("keeps signed-in users off the public landing page when visiting /", () => {
    authState.authenticated = true;
    authState.token = "jwt-token";
    const html = renderToStaticMarkup(
      React.createElement(
        RedirectIfAuthenticated,
        null,
        React.createElement("div", null, "Public Landing Page"),
      ),
    );
    expect(html).toContain("Opening your workspace");
    expect(html).not.toContain("Public Landing Page");
  });

  it("renders public content only when confirmed unauthenticated", () => {
    const html = renderToStaticMarkup(
      React.createElement(
        RedirectIfAuthenticated,
        null,
        React.createElement("div", null, "Public Landing Page"),
      ),
    );
    expect(html).toContain("Public Landing Page");
  });
});

describe("RequireAuth — protects /app/** routes", () => {
  beforeEach(() => {
    authState.token = null;
    authState.authenticated = false;
    authState.loading = false;
  });

  it("blocks protected workspace content when unauthenticated", () => {
    const html = renderToStaticMarkup(
      React.createElement(
        RequireAuth,
        null,
        React.createElement("div", null, "Private Org Team"),
      ),
    );
    expect(html).toContain("Redirecting to sign-in");
    expect(html).not.toContain("Private Org Team");
  });

  it("renders protected workspace content when authenticated via HttpOnly cookie or token", () => {
    authState.authenticated = true;
    authState.token = null; // HttpOnly cookie-only session
    const html = renderToStaticMarkup(
      React.createElement(
        RequireAuth,
        null,
        React.createElement("div", null, "Private Org Team"),
      ),
    );
    expect(html).toContain("Private Org Team");
  });
});
