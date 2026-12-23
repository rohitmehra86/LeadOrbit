import { describe, expect, it } from "vitest";
import { defaultAudienceDemographics, normalizeAudienceDemographics } from "./audienceTargeting";
import {
  DEFAULT_WA_QUESTIONS,
  DESCRIPTION_MAX,
  GOALS,
  HEADLINE_MAX,
  PROPERTY_TYPES,
  buildPack,
  clearCopyEdits,
  defaultBrief,
  defaultWaGreeting,
  describeProperty,
  fitText,
  flatAreaText,
  formatDisplayRange,
  formatTime12,
  normalizeTone,
  patchCopyEdit,
  resolveVariantCopy,
  scheduleCheck,
} from "./campaignWizard";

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

describe("ad copy", () => {
  const rich = {
    ...defaultBrief(),
    project: "Green Valley Heights Residency",
    developer: "Sunrise Builders",
    rera: "PBRERA-SAS80-PR0123",
    city: "Sahibzada Ajit Singh Nagar",
    price: "45",
    priceHigh: "90",
    landmarks: "Airport Road, Chandigarh University",
    feats: ["Gated society", "Clubhouse", "Power backup", "Park"],
    offer: "Free modular kitchen",
    offerEnd: "2026-12-31",
  };

  it("keeps every headline within 40 and every description within 30 characters", () => {
    for (const ptype of PROPERTY_TYPES) {
      for (const goal of GOALS) {
        const pack = buildPack({ ...rich, ptype, goal, rateFrom: "25000", rateTo: "32000", areaFrom: "900", areaTo: "1500" });
        for (const v of pack.variants) {
          expect(v.headline.length, v.headline).toBeLessThanOrEqual(HEADLINE_MAX);
          expect(v.description.length, v.description).toBeLessThanOrEqual(DESCRIPTION_MAX);
          expect(v.headline).not.toMatch(/[\s·:,&|-]$/);
        }
      }
    }
  });

  it("offers Family, Urgent offer and Investment versions", () => {
    expect(buildPack(rich).variants.map((v) => [v.id, v.tag])).toEqual([
      ["A", "Family"],
      ["B", "Urgent offer"],
      ["C", "Investment"],
    ]);
  });

  it("builds a line-by-line caption with developer, landmarks, amenities, offer and RERA", () => {
    const lines = buildPack(rich).variants[0].primaryText.split("\n");
    expect(lines[0]).toBe("Your family's next home: Green Valley Heights Residency. By Sunrise Builders.");
    expect(lines).toContain("📍 Near Airport Road, Chandigarh University | ✨ Gated society, Clubhouse, Power backup");
    expect(lines.some((l) => l.startsWith("🎁 Free modular kitchen (till 31 Dec)"))).toBe(true);
    expect(lines[lines.length - 1]).toMatch(/^RERA: PBRERA-SAS80-PR0123 · /);
  });

  it("drops empty lines when optional details are missing", () => {
    const text = buildPack({ ...rich, developer: "", landmarks: "", feats: [], offer: "", rera: "" }).variants[1].primaryText;
    expect(text).not.toMatch(/By |📍|✨|🎁|RERA|\n\n/);
    expect(text.split("\n")[0]).toBe("Last few units left at Green Valley Heights Residency!");
  });

  it("uses the chosen tone for the main copy and maps old tone names", () => {
    expect(buildPack({ ...rich, creativeTone: "investment" }).headline).toBe(buildPack(rich).variants[2].headline);
    expect(normalizeTone("professional")).toBe("family");
    expect(normalizeTone("investment-focused")).toBe("investment");
  });

  it("fitText falls back, then cuts at a whole word", () => {
    expect(fitText(["a long headline that will not fit", "short"], 10)).toBe("short");
    expect(fitText(["Premium flats near the airport road"], 20)).toBe("Premium flats near");
  });

  it("starts from generated copy and keeps dealer edits per variant", () => {
    const pack = buildPack(rich);
    const generated = pack.variants[0];
    expect(resolveVariantCopy(pack, defaultBrief(), "A").primaryText).toBe(generated.primaryText);

    const edited = {
      ...defaultBrief(),
      copyEdits: patchCopyEdit(defaultBrief(), "A", "primaryText", "Custom Shimla caption", generated.primaryText),
    };
    expect(resolveVariantCopy(pack, edited, "A").primaryText).toBe("Custom Shimla caption");
    expect(resolveVariantCopy(pack, edited, "A").headline).toBe(generated.headline);
    expect(resolveVariantCopy(pack, edited, "B").primaryText).toBe(pack.variants[1].primaryText);

    const reset = { ...edited, copyEdits: clearCopyEdits(edited, "A") };
    expect(resolveVariantCopy(pack, reset, "A").primaryText).toBe(generated.primaryText);
  });
});

describe("audience demographics on the brief", () => {
  it("starts with every age, gender and income, and restores a saved choice", () => {
    expect(defaultBrief()).toMatchObject(defaultAudienceDemographics());
    expect(
      normalizeAudienceDemographics({
        ...defaultBrief(),
        ageMin: 25,
        ageMax: 40,
        gender: "female",
        incomeBracket: "in_top_10",
        detailedTargeting: [{ id: "6003139266461", name: "Property" }],
      }),
    ).toMatchObject({
      ageMin: 25,
      ageMax: 40,
      gender: "female",
      incomeBracket: "in_top_10",
      detailedTargeting: [{ id: "6003139266461", name: "Property" }],
    });
    expect(normalizeAudienceDemographics({ ...defaultBrief(), gender: "all" }).gender).toBe("all");
  });
});

describe("WhatsApp lead destination", () => {
  it("defaults to the lead form page with three ready questions", () => {
    const b = defaultBrief();
    expect(b.leadDestination).toBe("website");
    expect(b.waGreeting).toBe("");
    expect(b.waQuestions).toEqual(DEFAULT_WA_QUESTIONS);
    // A copy, so editing one draft's questions never changes the defaults.
    expect(b.waQuestions).not.toBe(DEFAULT_WA_QUESTIONS);
  });

  it("default greeting names the project, matching the server", () => {
    expect(defaultWaGreeting(" Gilco Flats ")).toBe(
      "Hi! Thanks for your interest in Gilco Flats. How can we help you?",
    );
    expect(defaultWaGreeting("")).toContain("our project");
  });
});

describe("flat areas", () => {
  const flat = { ...defaultBrief(), ptype: "Flat", project: "Dev State", city: "Kharar", price: "45" };

  it("shows only the areas the dealer filled", () => {
    expect(flatAreaText({ ...flat, areaFrom: "650", areaTo: "1100", superFrom: "1000", superTo: "1600" })).toBe(
      "Carpet 650–1,100 sq ft · Super 1,000–1,600 sq ft",
    );
    expect(flatAreaText({ ...flat, builtFrom: "800" })).toBe("Built-up 800 sq ft");
    expect(flatAreaText(flat)).toBe("");
  });

  it("puts all three in the ad text, and never '0–0 sq ft'", () => {
    const full = buildPack({ ...flat, areaFrom: "650", areaTo: "1100", builtFrom: "800", builtTo: "1350", superFrom: "1000", superTo: "1600" });
    expect(full.variants[0].primaryText).toContain(
      "in Kharar · Carpet 650–1,100 sq ft · Built-up 800–1,350 sq ft · Super 1,000–1,600 sq ft",
    );
    const empty = buildPack(flat).variants.map((v) => v.primaryText).join("\n");
    expect(empty).not.toMatch(/0–0|sq ft/);
  });

  it("flags a super area range that goes backwards", () => {
    expect(describeProperty({ ...flat, superFrom: "1600", superTo: "1000" }).rangeError).toContain("super area");
  });
});
