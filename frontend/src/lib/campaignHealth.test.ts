import { describe, expect, it } from "vitest";
import {
  type Performance,
  type PerfStats,
  compactCount,
  costRating,
  costPerResult,
  daysLeft,
  daysOfFunds,
  formatAmount,
  formatSpend,
  healthTips,
  moneyStatus,
  moneyStillNeeded,
  results,
} from "./campaignHealth";

const NOW = new Date("2026-12-22T06:30:00Z");

function stats(p: Partial<PerfStats> = {}): PerfStats {
  return { impressions: 0, reach: 0, frequency: 0, spend: 0, clicks: 0, ctr: 0, cpm: 0, metaLeads: 0, chats: 0, ...p };
}

function perf(p: Partial<Performance> = {}): Performance {
  return {
    demo: false,
    live: true,
    currency: "INR",
    leads: 0,
    totals: stats(),
    today: stats(),
    days: [],
    budget: {
      type: "daily",
      amount: 500,
      remaining: 200,
      startTime: "2026-12-15T03:30:00Z",
      endTime: "2026-12-31T15:30:00Z",
      deliveryStatus: "ACTIVE",
      learning: "SUCCESS",
    },
    account: {
      currency: "INR",
      status: "ok",
      statusText: "Active",
      amountSpent: 0,
      spendCap: null,
      spendCapLeft: null,
      balanceDue: 0,
      prepaid: false,
      funding: "Visa *1234",
      hasPaymentMethod: true,
      available: null,
      billingUrl: null,
    },
    warnings: [],
    ...p,
  };
}

const ids = (p: Performance, active = true) => healthTips(p, active, NOW).map((t) => t.id);

describe("numbers", () => {
  it("counts results without double-counting Meta and LeadOrbit leads", () => {
    expect(results(5, stats({ metaLeads: 4, chats: 3 }))).toBe(8);
    expect(results(2, stats({ metaLeads: 6 }))).toBe(6);
    expect(results(3, null)).toBe(3);
    expect(costPerResult(1000, 4)).toBe(250);
    expect(costPerResult(1000, 0)).toBeNull();
  });

  it("works out days and money left", () => {
    expect(daysLeft("2026-12-31T15:30:00Z", NOW)).toBe(10);
    expect(daysLeft(null, NOW)).toBeNull();
    const p = perf();
    expect(moneyStillNeeded(p.budget, 0, NOW)).toBe(5000);
    expect(moneyStillNeeded({ ...p.budget!, type: "lifetime", amount: 10000, remaining: 4000 }, 6000, NOW)).toBe(4000);
    expect(daysOfFunds({ ...p.account!, available: 1200 }, p.budget, NOW)).toBe(2);
  });

  it("formats money and counts the Indian way", () => {
    expect(formatAmount(3150)).toBe("₹3,150");
    expect(formatAmount(123456.5)).toBe("₹1,23,456.50");
    expect(formatAmount(12.5, "usd")).toBe("USD 12.50");
    expect(compactCount(950)).toBe("950");
    expect(compactCount(18400)).toBe("18.4K");
    expect(compactCount(250000)).toBe("2.5L");
  });

  it("shows Meta spend and a dash when Meta has not reported spend", () => {
    expect(formatSpend(26.27)).toBe("₹26.27");
    expect(formatSpend(0)).toBe("₹0");
    expect(formatSpend(null)).toBe("—");
    expect(formatSpend(undefined)).toBe("—");
  });
});

describe("healthTips", () => {
  it("puts payment problems first, even before going live", () => {
    const p = perf({ account: { ...perf().account!, status: "payment", statusText: "Payment overdue", balanceDue: 800 } });
    const tips = healthTips(p, false, NOW);
    expect(tips[0]).toMatchObject({ id: "account", tone: "bad", action: "billing" });
    expect(tips[0].body).toContain("₹800");
  });

  it("warns when prepaid funds won't last", () => {
    const p = perf({ account: { ...perf().account!, prepaid: true, available: 600, funding: "Available balance (₹600.00 INR)" } });
    const tip = healthTips(p, false, NOW).find((t) => t.id === "funds")!;
    expect(tip.title).toContain("1 more day");
    expect(tip.body).toContain("Add about ₹4,400");
  });

  it("flags an ad nobody taps and one shown too often", () => {
    const p = perf({ totals: stats({ impressions: 20000, reach: 4000, frequency: 5, clicks: 60, ctr: 0.3, spend: 2000 }) });
    expect(ids(p)).toEqual(expect.arrayContaining(["low-ctr", "frequency", "clicks-no-leads"]));
  });

  it("praises cheap leads and asks to call them fast", () => {
    const p = perf({ leads: 10, totals: stats({ impressions: 9000, clicks: 150, ctr: 1.6, spend: 1500 }) });
    const list = ids(p);
    expect(list).toContain("cpl-good");
    expect(list).toContain("follow-up");
    expect(list).not.toContain("cpl-high");
  });

  it("calls costly leads costly", () => {
    const p = perf({ leads: 3, totals: stats({ impressions: 9000, clicks: 90, ctr: 1, spend: 3000 }) });
    expect(ids(p)).toContain("cpl-high");
  });

  it("notices an active ad with no delivery and the learning phase", () => {
    expect(ids(perf())).toContain("no-delivery");
    const learning = perf({ totals: stats({ impressions: 500, spend: 80 }), budget: { ...perf().budget!, learning: "LEARNING" } });
    expect(ids(learning)).toContain("learning");
  });

  it("gives only money tips for a paused campaign", () => {
    const p = perf({ totals: stats({ impressions: 20000, ctr: 0.2, frequency: 6 }) });
    expect(ids(p, false)).toEqual([]);
  });

  it("reminds to extend when ending soon", () => {
    const p = perf({ totals: stats({ impressions: 900, spend: 100 }), budget: { ...perf().budget!, endTime: "2026-12-23T15:30:00Z" } });
    expect(healthTips(p, true, NOW).find((t) => t.id === "ending")?.title).toBe("Ends in 2 days");
  });
});

describe("funds tip", () => {
  it("stays quiet when the balance covers the days left", () => {
    const p = perf({
      budget: { ...perf().budget!, endTime: "2026-12-24T06:30:00Z" },
      account: { ...perf().account!, prepaid: true, available: 1200 },
    });
    expect(healthTips(p, false, NOW).map((t) => t.id)).not.toContain("funds");
  });
});

describe("report card words", () => {
  it("rates cost per lead only once there are 3 leads", () => {
    expect(costRating(150, 2)).toBeNull();
    expect(costRating(150, 5)?.word).toBe("Cheap");
    expect(costRating(450, 5)?.word).toBe("Normal");
    expect(costRating(900, 5)).toEqual({ tone: "warn", word: "Costly" });
  });

  it("says in one line whether payments are fine", () => {
    expect(moneyStatus(perf(), NOW)).toEqual({ tone: "good", text: "Payments fine: pays with Visa *1234." });
    const base = perf().account!;
    expect(moneyStatus(perf({ account: { ...base, hasPaymentMethod: false, funding: null } }), NOW)?.tone).toBe("bad");
    const low = moneyStatus(perf({ account: { ...base, prepaid: true, available: 800 } }), NOW);
    expect(low).toEqual({ tone: "warn", text: "₹800 balance left: enough for about 1 day of ads." });
    expect(moneyStatus(perf({ account: { ...base, prepaid: true, available: 99.99 }, budget: { ...perf().budget!, amount: 1000 } }), NOW)).toEqual({
      tone: "bad",
      text: "Only ₹99.99 balance left. That's less than one day of ads (₹1,000 a day).",
    });
    expect(moneyStatus(perf({ account: { ...base, status: "payment", statusText: "Payment failed" } }), NOW)?.text).toMatch(/^Payment failed\. Your ads may stop/);
  });
});
