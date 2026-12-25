import { describe, expect, it } from "vitest";
import { type ListRow, listTotals, searchRows, sortRows } from "./campaignList";

const row = (name: string, createdAt: string, spend: number | null, leads: number, phase: ListRow["phase"] = "live", geo = ""): ListRow => ({
  c: { name, createdAt, geo },
  s: { spend, leads },
  phase,
  demo: false,
});

const a = row("Instant Property – Flat", "2026-12-25T10:00:00Z", 900, 3, "live", "Una");
const b = row("Raj Property – Flat", "2026-12-17T10:00:00Z", 2000, 20, "paused", "Kharar");
const c = row("Template Property – Plot", "2026-12-20T10:00:00Z", 300, 0, "not_live", "Kharar");

describe("campaign list", () => {
  it("searches name and area, any word order, ignoring case", () => {
    expect(searchRows([a, b, c], "kharar").map((r) => r.c.name)).toEqual([b.c.name, c.c.name]);
    expect(searchRows([a, b, c], "flat RAJ")).toEqual([b]);
    expect(searchRows([a, b, c], "   ")).toHaveLength(3);
  });

  it("sorts by newest, leads, spend and cheapest lead (no leads last)", () => {
    expect(sortRows([b, c, a], "newest")).toEqual([a, c, b]);
    expect(sortRows([a, b, c], "leads")).toEqual([b, a, c]);
    expect(sortRows([a, b, c], "spend")).toEqual([b, a, c]);
    // Raj: ₹100 per lead, Instant: ₹300 per lead, Template: no leads.
    expect(sortRows([c, a, b], "cpl")).toEqual([b, a, c]);
  });

  it("totals real campaigns only", () => {
    const demo = { ...row("Demo", "2026-12-01T00:00:00Z", 5000, 50), demo: true };
    expect(listTotals([a, b, c, demo])).toMatchObject({ spend: 3200, leads: 23, costPerLead: 3200 / 23, live: 1, campaigns: 3 });
    const visited = { ...a, s: { spend: 1600, leads: 8, funnel: { siteVisits: 4, deals: 1 } } };
    expect(listTotals([visited, b])).toMatchObject({ siteVisits: 4, costPerVisit: (1600 + (b.s?.spend ?? 0)) / 4, deals: 1 });
    expect(listTotals([b]).costPerVisit).toBeNull();
    expect(listTotals([c]).costPerLead).toBeNull();
  });
});
