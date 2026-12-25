import { describe, expect, it } from "vitest";
import { funnelLine, funnelSteps, hasFollowUp, headlineCost } from "./leadFunnel";

const f = { leads: 23, contacted: 15, siteVisits: 6, deals: 1 };

describe("lead funnel", () => {
  it("works out the cost of each step", () => {
    const steps = funnelSteps(f, 2900);
    expect(steps.map((s) => s.count)).toEqual([23, 15, 6, 1]);
    expect(steps[2]).toMatchObject({ label: "site visits", costEach: 2900 / 6 });
    expect(steps[3]).toMatchObject({ label: "deal", costEach: 2900 });
    expect(funnelSteps({ ...f, deals: 0 }, 0)[0].costEach).toBeNull();
    expect(funnelSteps(null, 100)[3]).toMatchObject({ count: 0, costEach: null });
  });

  it("writes a short line and picks the most useful cost", () => {
    expect(funnelLine(f)).toBe("23 leads → 6 site visits → 1 deal");
    expect(funnelLine({ leads: 4, contacted: 2, siteVisits: 0, deals: 0 })).toBe("4 leads → 2 talked to");
    expect(funnelLine({ leads: 1, contacted: 0, siteVisits: 0, deals: 0 })).toBe("1 lead");
    expect(headlineCost(f, 2900)).toEqual({ label: "per deal", value: 2900 });
    expect(headlineCost({ ...f, deals: 0 }, 3000)).toEqual({ label: "per site visit", value: 500 });
    expect(headlineCost(f, null)).toBeNull();
  });

  it("knows whether leads were followed up", () => {
    expect(hasFollowUp(f)).toBe(true);
    expect(hasFollowUp({ leads: 3, contacted: 0, siteVisits: 0, deals: 0 })).toBe(false);
    expect(hasFollowUp(undefined)).toBe(false);
  });
});
