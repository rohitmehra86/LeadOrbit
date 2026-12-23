import { describe, expect, it } from "vitest";
import { PLACEMENTS } from "./creativeMedia";
import {
  DETAILED_TARGETING_NOTE,
  HOUSING_TARGETING_NOTE,
  audienceDemographicsLine,
  creativeUsesTextOverlay,
  defaultAudienceDemographics,
  normalizeAudienceDemographics,
  normalizeDetailedTargeting,
  whoToTargetReviewNote,
} from "./audienceTargeting";

describe("audience demographics", () => {
  it("defaults to Meta's open housing range", () => {
    expect(defaultAudienceDemographics()).toEqual({
      ageMin: 18,
      ageMax: 65,
      gender: "all",
      incomeBracket: "all",
      detailedTargeting: [],
    });
  });

  it("restores saved age, gender and India income, and drops unknown values", () => {
    expect(
      normalizeAudienceDemographics({
        ageMin: 28,
        ageMax: 45,
        gender: "female",
        incomeBracket: "in_top_10",
      }),
    ).toEqual({
      ageMin: 28,
      ageMax: 45,
      gender: "female",
      incomeBracket: "in_top_10",
      detailedTargeting: [],
    });
    expect(normalizeAudienceDemographics({ ageMin: 12, ageMax: 90, gender: "other" as never, incomeBracket: "usd" as never })).toEqual(
      defaultAudienceDemographics(),
    );
    expect(normalizeAudienceDemographics({ ageMin: 50, ageMax: 30 })).toMatchObject({ ageMin: 30, ageMax: 50 });
  });

  it("prints the review line from the saved choices", () => {
    expect(
      audienceDemographicsLine({ ageMin: 30, ageMax: 55, gender: "male", incomeBracket: "in_21_30" }),
    ).toBe("Ages 30–55 · Men · Household income (India): 21–30%");
  });

  it("keeps All genders as the default and restores it from a draft", () => {
    expect(defaultAudienceDemographics().gender).toBe("all");
    expect(normalizeAudienceDemographics({}).gender).toBe("all");
    expect(normalizeAudienceDemographics({ gender: "all" }).gender).toBe("all");
    expect(audienceDemographicsLine(defaultAudienceDemographics())).toContain("All genders");
  });

  it("says publish sends the selected age and excludes unknown WhatsApp age", () => {
    expect(HOUSING_TARGETING_NOTE).toContain("Publish sends the selected age");
    expect(HOUSING_TARGETING_NOTE).toContain("unknown age on WhatsApp");
    expect(HOUSING_TARGETING_NOTE).not.toContain("map areas only");
  });

  it("restores saved detailed-targeting interests and drops invalid rows", () => {
    expect(
      normalizeDetailedTargeting([
        { id: "6003139266461", name: "Property", path: ["Interests", "Real estate"] },
        { id: "bad", name: "Nope" },
        { id: "6003139266461", name: "Property again" },
      ]),
    ).toEqual([{ id: "6003139266461", name: "Property", path: ["Interests", "Real estate"] }]);
    expect(
      audienceDemographicsLine({
        ageMin: 35,
        ageMax: 65,
        detailedTargeting: [{ id: "6003139266461", name: "Property" }],
      }),
    ).toContain("Interests: Property");
  });

  it("says Meta filters the ad to people who match the chosen interests", () => {
    expect(DETAILED_TARGETING_NOTE).toContain("Filtering will happen");
    expect(DETAILED_TARGETING_NOTE).toContain("Meta applies that filter");
    expect(whoToTargetReviewNote({ ageMin: 35, ageMax: 65 })).not.toContain("Selected interests");
    expect(
      whoToTargetReviewNote({
        ageMin: 35,
        ageMax: 65,
        detailedTargeting: [{ id: "6003139266461", name: "Property" }],
      }),
    ).toContain("Selected interests filter who sees the ad");
  });
});

describe("creative text overlay", () => {
  it("draws the image layover on photos only", () => {
    expect(creativeUsesTextOverlay("image")).toBe(true);
    expect(creativeUsesTextOverlay("video")).toBe(false);
  });

  it("keeps video clean on every wizard preview placement", () => {
    expect(PLACEMENTS.map((p) => p.id)).toEqual(["feed_1_1", "feed_4_5", "feed_1_91", "story_9_16"]);
    for (const placement of PLACEMENTS) {
      expect(creativeUsesTextOverlay("video"), placement.id).toBe(false);
    }
  });
});
