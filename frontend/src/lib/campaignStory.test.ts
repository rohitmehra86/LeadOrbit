import { describe, expect, it } from "vitest";
import {
  type Performance,
  type PerfStats,
  bestDesign,
  funnel,
  platformSummary,
  quickActions,
  trend,
  verdict,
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
      remaining: 40,
      startTime: "2026-12-15T03:30:00Z",
      endTime: "2026-12-31T15:30:00Z",
      deliveryStatus: "ACTIVE",
      learning: "SUCCESS",
    },
    warnings: [],
    ...p,
  };
}

describe("verdict", () => {
  it("says it's too early in the first two days", () => {
    const p = perf({ totals: stats({ impressions: 800, spend: 300 }), budget: { ...perf().budget!, startTime: "2026-12-21T12:00:00Z" } });
    expect(verdict(p, true, NOW).title).toBe("Just started: too early to judge");
  });

  it("judges cost per lead once it has run a while", () => {
    expect(verdict(perf({ leads: 20, totals: stats({ impressions: 30000, spend: 3000 }) }), true, NOW)).toMatchObject({ tone: "good", title: "Working well: 20 leads at ₹150 each" });
    expect(verdict(perf({ leads: 8, totals: stats({ impressions: 30000, spend: 3000 }) }), true, NOW).title).toBe("Working: 8 leads at ₹375 each");
    expect(verdict(perf({ leads: 3, totals: stats({ impressions: 30000, spend: 3000 }) }), true, NOW).tone).toBe("warn");
    expect(verdict(perf({ totals: stats({ impressions: 30000, spend: 3000 }) }), true, NOW)).toMatchObject({ tone: "bad", title: "No leads yet after ₹3,000" });
  });

  it("covers paused, finished, not shown and payment problems", () => {
    expect(verdict(perf({ totals: stats({ spend: 900, impressions: 5000 }) }), false, NOW).title).toBe("Paused: nothing is spending");
    expect(verdict(perf(), false, NOW).title).toBe("Not live yet");
    expect(verdict(perf({ leads: 4, totals: stats({ spend: 1000, impressions: 9000 }), budget: { ...perf().budget!, endTime: "2026-12-20T00:00:00Z" } }), true, NOW).title).toBe("Finished: 4 leads for ₹1,000");
    expect(verdict(perf(), true, NOW).title).toBe("Your ad isn't being shown");
    const pay = perf({
      account: { currency: "INR", status: "payment", statusText: "Payment failed", amountSpent: 0, spendCap: null, spendCapLeft: null, balanceDue: 0, prepaid: false, funding: null, hasPaymentMethod: false, available: null, billingUrl: null },
    });
    expect(verdict(pay, true, NOW).tone).toBe("bad");
  });
});

describe("story parts", () => {
  it("builds the saw → tapped → enquired chain", () => {
    const f = funnel(perf({ leads: 6, totals: stats({ reach: 9000, impressions: 18000, clicks: 240 }) }));
    expect(f.map((s) => s.value)).toEqual([9000, 240, 6]);
    expect(f[1].hint).toBe("2.7% of people");
    expect(f[2].hint).toBe("2.5% of those who tapped");
    expect(funnel(perf({ totals: stats({ reach: 100, clicks: 10, chats: 3 }) }))[2].label).toBe("started a WhatsApp chat");
  });

  it("compares the last 3 days with the days before", () => {
    const day = (spend: number, leads: number) => ({ ...stats({ spend, metaLeads: leads }), date: "2026-12-1" });
    expect(trend(perf({ days: [day(500, 1), day(500, 1), day(500, 1), day(500, 1), day(500, 3), day(500, 3), day(500, 3)] }))?.direction).toBe("better");
    expect(trend(perf({ days: [day(500, 3), day(500, 3), day(500, 3), day(500, 3), day(500, 1), day(500, 0), day(500, 1)] }))?.direction).toBe("worse");
    expect(trend(perf({ days: [day(500, 2), day(500, 2), day(500, 2), day(500, 2), day(500, 2)] }))?.direction).toBe("steady");
    expect(trend(perf({ days: [day(500, 1), day(500, 1)] }))).toBeNull();
  });

  it("names the platform and design that bring most leads", () => {
    const p = perf({
      platforms: [
        { ...stats({ impressions: 900, spend: 100, metaLeads: 3 }), platform: "facebook" },
        { ...stats({ impressions: 600, spend: 80, metaLeads: 5 }), platform: "instagram" },
      ],
      designs: [
        { ...stats({ impressions: 900, clicks: 30, metaLeads: 2 }), adId: "1", name: "band", status: "ACTIVE", imageUrl: "" },
        { ...stats({ impressions: 400, clicks: 12, metaLeads: 4 }), adId: "2", name: "split", status: "ACTIVE", imageUrl: "" },
        { ...stats(), adId: "3", name: "poster", status: "ACTIVE", imageUrl: "" },
      ],
    });
    expect(platformSummary(p)).toBe("Instagram brought the most leads (5 of 8).");
    expect(bestDesign(p)?.adId).toBe("2");
    expect(platformSummary(perf())).toBeNull();
  });

  it("offers one-tap budget raise and extension only for a working ad", () => {
    const good = perf({ leads: 10, totals: stats({ impressions: 20000, spend: 2500 }), budget: { ...perf().budget!, endTime: "2026-12-23T15:30:00Z" } });
    const acts = quickActions(good, true, NOW);
    expect(acts.map((a) => a.kind)).toEqual(["budget", "extend"]);
    expect(acts[0]).toMatchObject({ budgetAmount: 600, label: "Raise daily budget to ₹600" });
    expect(quickActions(perf({ totals: stats({ spend: 2500 }) }), true, NOW)).toEqual([]);
    expect(quickActions(good, false, NOW)).toEqual([]);
  });
});
