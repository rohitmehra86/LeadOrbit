import { describe, expect, it } from "vitest";
import { budgetDatesChanges, toLocalInput } from "./BudgetDatesDialog";

describe("budget and dates pop-up", () => {
  const before = { amount: 1000, endTime: "2027-01-24T15:30:00.000Z" };

  it("sends only what changed", () => {
    expect(budgetDatesChanges(before, "1000", toLocalInput(before.endTime))).toEqual({ body: {}, error: "" });
    expect(budgetDatesChanges(before, "1500", toLocalInput(before.endTime)).body).toEqual({ budgetAmount: 1500 });
    const later = toLocalInput("2027-02-10T15:30:00.000Z");
    expect(budgetDatesChanges(before, "1000", later).body).toEqual({ endTime: "2027-02-10T15:30:00.000Z" });
  });

  it("explains bad input in plain words", () => {
    expect(budgetDatesChanges(before, "", "").error).toBe("Enter a budget in rupees.");
    expect(budgetDatesChanges(before, "1000", toLocalInput(new Date(Date.now() + 60_000).toISOString())).error).toMatch(/at least an hour/);
  });

  it("formats times for the date-time box and leaves blanks empty", () => {
    expect(toLocalInput(null)).toBe("");
    expect(toLocalInput("nonsense")).toBe("");
    expect(toLocalInput("2027-01-24T15:30:00.000Z")).toMatch(/^2027-01-2\dT\d\d:\d\d$/);
  });
});
