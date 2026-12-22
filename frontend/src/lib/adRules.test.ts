import { describe, expect, it } from "vitest";
import { checkAd, checkBriefRera, checkTexts, hasBlocking } from "./adRules";
import { buildPack, defaultBrief } from "./campaignWizard";

const rules = (text: string) => checkTexts([{ field: "Offer", text }]).map((h) => h.rule);

describe("checkTexts", () => {
  it("blocks guaranteed returns in English and Hinglish", () => {
    expect(rules("Guaranteed returns of 12%")).toContain("guaranteed_returns");
    expect(rules("Assured rental income")).toContain("guaranteed_returns");
    expect(rules("pakka return milega")).toContain("guaranteed_returns");
    expect(rules("Returns guaranteed!")).toContain("guaranteed_returns");
  });

  it("blocks double-your-money, risk-free and discriminatory text", () => {
    expect(rules("Double your money in 3 years")).toContain("double_money");
    expect(rules("100% safe investment")).toContain("risk_free");
    expect(rules("Zero risk")).toContain("risk_free");
    expect(rules("Only for Jains")).toContain("discrimination");
    expect(rules("Veg only society")).toContain("discrimination");
    expect(rules("No bachelors")).toContain("discrimination");
  });

  it("warns on softer claims", () => {
    const hits = checkTexts([{ field: "Offer", text: "Best project, RERA approved, 100% loan" }]);
    expect(hits.map((h) => h.rule)).toEqual(expect.arrayContaining(["superlative", "rera_approved", "loan_guarantee"]));
    expect(hasBlocking(hits)).toBe(false);
    expect(rules("Are you an NRI?")).toContain("personal_attributes");
    expect(rules("No.1 builder")).toContain("superlative");
    expect(rules("#1 choice")).toContain("superlative");
    expect(rules("Eligible for PM Awas Yojana subsidy")).toContain("politics");
    expect(rules("Govt scheme benefit")).toContain("politics");
    expect(rules("Near MP Nagar, Bhopal")).not.toContain("politics");
  });

  it("passes ordinary property text", () => {
    for (const t of [
      "Free modular kitchen till 31 Dec",
      "Near Chandigarh University, Airport Road",
      "RERA registered · Clear title",
      "Perfect for families",
      "NRI-friendly payment plan",
      "Limited-period offer!",
      "Ready to move, no brokerage",
    ]) {
      expect(rules(t), t).toEqual([]);
    }
  });

  it("returns what matched and blocks first", () => {
    const hits = checkTexts([{ field: "Offer", text: "Best deal with assured returns" }]);
    expect(hits[0]).toMatchObject({ level: "block", field: "Offer", match: "assured returns" });
  });
});

describe("checkBriefRera", () => {
  it("warns when a new project has no RERA number", () => {
    expect(checkBriefRera({ status: "Under construction", rera: "", agentRera: "", developer: "" })[0].rule).toBe("rera_missing");
    expect(checkBriefRera({ status: "Pre-launch", rera: "", agentRera: "", developer: "" })[0].why).toMatch(/before/);
  });

  it("does not ask for RERA on ready or resale property", () => {
    expect(checkBriefRera({ status: "Ready to move", rera: "", agentRera: "", developer: "" })).toEqual([]);
  });

  it("flags a too-short number and suggests the agent number", () => {
    const hits = checkBriefRera({ status: "Under construction", rera: "12", agentRera: "", developer: "Miro" });
    expect(hits.map((h) => h.rule)).toEqual(["rera_short", "agent_rera"]);
  });
});

describe("checkAd", () => {
  it("finds nothing blocking in the generated copy of a clean brief", () => {
    const b = { ...defaultBrief(), project: "VRS Greens", city: "Kharar", price: "45", rera: "PBRERA-SAS80-PR0001" };
    for (const v of buildPack(b).variants) {
      expect(hasBlocking(checkAd(b, v))).toBe(false);
    }
  });

  it("reports a phrase once even when the generated copy repeats it", () => {
    const b = { ...defaultBrief(), project: "VRS Greens", offer: "Assured returns", rera: "PBRERA-SAS80-PR0001" };
    const v = buildPack(b).variants[0];
    expect(checkAd(b, v).filter((h) => h.rule === "guaranteed_returns")).toHaveLength(1);
  });
});
