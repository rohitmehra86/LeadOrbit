import { describe, expect, it } from "vitest";
import { adopt, initialNav, onUrl, wizardView, type WizardNav } from "./wizardNav";

const view = (nav: WizardNav) => wizardView(nav, new URLSearchParams(nav.search));

describe("wizard navigation", () => {
  it("shows the drafts page for a bare /wizard and the editor for new/draft links", () => {
    expect(view(initialNav(""))).toBe("drafts");
    expect(view(initialNav("new=1"))).toBe("editor");
    expect(view(initialNav("draft=abc"))).toBe("editor");
    // A refreshed post-launch URL is not the editor's any more.
    expect(view(initialNav("launched=abc"))).toBe("drafts");
  });

  it("keeps the same editor through its own URL rewrites", () => {
    let nav = initialNav("new=1");
    for (const next of ["new=k3y", "draft=d1", "draft=d2", "launched=d2"]) {
      nav = onUrl(adopt(nav, next), next);
      expect(nav.n).toBe(0);
      expect(view(nav)).toBe("editor");
    }
  });

  it("tolerates a render between adopt() and the router applying the URL", () => {
    let nav = adopt(initialNav("new=1"), "new=k3y");
    nav = onUrl(nav, "new=1"); // stale render: nothing changed yet
    nav = onUrl(nav, "new=k3y");
    expect(nav.n).toBe(0);
  });

  it("starts a fresh editor for any navigation it didn't make", () => {
    let nav = onUrl(adopt(initialNav("new=1"), "draft=d1"), "draft=d1");
    nav = onUrl(nav, "new=1"); // header "New campaign"
    expect(nav.n).toBe(1);
    nav = onUrl(nav, ""); // sidebar → drafts page
    expect(view(nav)).toBe("drafts");
    nav = onUrl(nav, "draft=d1"); // Resume the same draft again
    expect(nav.n).toBe(3);
    expect(view(nav)).toBe("editor");
  });

  it("after launch, a New campaign link remounts even if the session began as new=1", () => {
    let nav = onUrl(adopt(initialNav("new=1"), "launched=d1"), "launched=d1");
    nav = onUrl(nav, "new=1");
    expect(nav.n).toBe(1);
  });
});
