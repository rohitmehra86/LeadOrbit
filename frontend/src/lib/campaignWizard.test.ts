import { describe, expect, it } from "vitest";
import { buildPack, defaultBrief, formatDisplayRange, formatTime12, scheduleCheck } from "./campaignWizard";

/** 8 Dec 2026, 10:00 IST. */
const NOW = Date.parse("2026-12-08T10:00:00+05:30");
const base = { startDate: "2026-12-10", startTime: "09:00", endDate: "2027-01-09", endTime: "21:00", budgetType: "daily" as const };

describe("scheduleCheck", () => {
  it("accepts a normal future window", () => {
    expect(scheduleCheck(base, NOW)).toEqual({ error: "", note: "" });
  });

  it("requires an end for lifetime budgets but not for daily", () => {
    expect(scheduleCheck({ ...base, endDate: "", budgetType: "lifetime" }, NOW).error).toMatch(/lifetime budget/);
    expect(scheduleCheck({ ...base, endDate: "" }, NOW)).toEqual({ error: "", note: expect.stringMatching(/until you pause/) });
  });

  it("applies Meta's 24-hour rule for daily budgets, 1 hour for lifetime, and blocks past ends", () => {
    // Daily budget: Meta needs > 24 h between start and end.
    expect(scheduleCheck({ ...base, endDate: "2026-12-11", endTime: "09:00" }, NOW).error).toMatch(/24 hours/);
    expect(scheduleCheck({ ...base, endDate: "2026-12-11", endTime: "09:01" }, NOW).error).toBe("");
    // Lifetime budget: short runs allowed, but not under an hour or backwards.
    const life = { ...base, budgetType: "lifetime" as const };
    expect(scheduleCheck({ ...life, endDate: "2026-12-10", endTime: "15:00" }, NOW).error).toBe("");
    expect(scheduleCheck({ ...life, endDate: "2026-12-10", endTime: "09:30" }, NOW).error).toMatch(/1 hour/);
    expect(scheduleCheck({ ...life, endDate: "2026-12-09" }, NOW).error).toMatch(/1 hour/);
    expect(scheduleCheck({ ...base, startDate: "2026-12-01", endDate: "2026-12-07" }, NOW).error).toMatch(/passed/);
  });

  it("explains that a past start begins on activation", () => {
    expect(scheduleCheck({ ...base, startDate: "2026-12-08", startTime: "08:00" }, NOW).note).toMatch(/activate/);
  });
});

describe("time display", () => {
  it("formats 12-hour times and ranges", () => {
    expect(formatTime12("09:00")).toBe("9:00 am");
    expect(formatTime12("21:30")).toBe("9:30 pm");
    expect(formatTime12("00:15")).toBe("12:15 am");
    expect(formatDisplayRange("2026-12-10", "2027-01-09", "09:00", "21:00")).toMatch(/9:00 am .* 9:00 pm/);
  });
});

describe("city", () => {
  it("never defaults to a hard-coded city", () => {
    const b = defaultBrief();
    expect(b.city).toBe("");
    const allText = (p: ReturnType<typeof buildPack>) =>
      [p.campaignName, ...p.variants.flatMap((v) => [v.headline, v.primaryText])].join(" | ");
    const blank = allText(buildPack(b));
    expect(blank).not.toMatch(/Pune/);
    expect(blank).toMatch(/your area/);
    expect(allText(buildPack({ ...b, city: "Rajpura" }))).toMatch(/Rajpura/);
  });
});
