import { describe, expect, it } from "vitest";
import {
  budgetMetricLabel,
  formatCount,
  formatMetricMoney,
  goLiveChecklist,
  matchesFilter,
  placementLabel,
  primaryAction,
  readyToGoLive,
  scheduleLabel,
  type ChecklistInput,
} from "./campaignPhase";

const NOW = new Date("2026-12-15T10:00:00Z");

function input(over: Partial<ChecklistInput> = {}): ChecklistInput {
  return {
    hasText: true,
    hasMedia: true,
    areaCount: 1,
    countries: 0,
    radiusKm: 18,
    budgetAmount: 500,
    budgetLabel: "₹500/day",
    startTime: "2026-12-15T08:28:00Z",
    endTime: "2027-01-06T15:30:00Z",
    placements: "Facebook + Instagram",
    instagram: "adileadparmar",
    reviewState: "PENDING_REVIEW",
    reviewMessages: 0,
    unsavedChanges: false,
    now: NOW,
    ...over,
  };
}

describe("campaign phases", () => {
  it("filters group phases the way the tabs promise", () => {
    expect(matchesFilter("in_review", "live")).toBe(true);
    expect(matchesFilter("not_live", "live")).toBe(false);
    expect(matchesFilter("rejected", "attention")).toBe(true);
    expect(matchesFilter("paused", "ended")).toBe(true);
    expect(matchesFilter("ended", "all")).toBe(true);
  });

  it("shows one obvious action per phase", () => {
    expect(primaryAction("not_live").label).toBe("Review & go live");
    expect(primaryAction("rejected").label).toBe("Fix & resubmit");
    expect(primaryAction("live").label).toBe("View & edit");
  });

  it("labels placements and schedules", () => {
    expect(placementLabel(["facebook", "instagram"])).toBe("Facebook + Instagram");
    expect(placementLabel([])).toBe("Automatic placements");
    expect(placementLabel(["facebook", "instagram"], true)).toBe("Facebook + Instagram Reels");
    expect(scheduleLabel(null, null)).toBe("");
    expect(scheduleLabel("2026-12-15T08:00:00Z", null)).toMatch(/^From /);
  });
});

describe("go-live checklist", () => {
  it("is ready for a complete Facebook + Instagram ad", () => {
    const items = goLiveChecklist(input());
    expect(readyToGoLive(items)).toBe(true);
    expect(items.find((c) => c.id === "instagram")?.status).toBe("ok");
    expect(items.find((c) => c.id === "budget")?.detail).toContain("starts as soon as you go live");
  });

  it("blocks on unsaved changes, a past end date or Meta rejection", () => {
    expect(readyToGoLive(goLiveChecklist(input({ unsavedChanges: true })))).toBe(false);
    expect(readyToGoLive(goLiveChecklist(input({ endTime: "2026-12-01T00:00:00Z" })))).toBe(false);
    expect(readyToGoLive(goLiveChecklist(input({ reviewState: "DISAPPROVED" })))).toBe(false);
    expect(readyToGoLive(goLiveChecklist(input({ areaCount: 0, countries: 0 })))).toBe(false);
  });

  it("shows a dash when Meta has not reported a listing metric", () => {
    expect(formatCount(null)).toBe("—");
    expect(formatCount(undefined)).toBe("—");
    expect(formatCount(12)).toBe("12");
    expect(formatMetricMoney(null)).toBe("—");
    expect(formatMetricMoney(0)).toMatch(/0/);
    expect(budgetMetricLabel(null, "daily")).toBe("—");
    expect(budgetMetricLabel(500, "daily")).toContain("500");
    expect(budgetMetricLabel(500, "daily")).toContain("/day");
  });

  it("only warns (doesn't block) for Facebook-only or whole-country ads", () => {
    const items = goLiveChecklist(input({ instagram: null, areaCount: 0, countries: 1 }));
    expect(items.find((c) => c.id === "instagram")?.status).toBe("warn");
    expect(items.find((c) => c.id === "audience")?.status).toBe("warn");
    expect(readyToGoLive(items)).toBe(true);
  });
});
