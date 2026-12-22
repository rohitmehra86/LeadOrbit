import { describe, expect, it } from "vitest";
import { commentIntent, contactLine, suggestReply } from "./commentReplies";
import { explainReview, explainReviews } from "./metaReview";

describe("comment replies", () => {
  it("reads common English and Hinglish questions", () => {
    expect(commentIntent("Price kitna hai 2 BHK ka?")).toBe("price");
    expect(commentIntent("rate?")).toBe("price");
    expect(commentIntent("Location kahan hai exactly?")).toBe("location");
    expect(commentIntent("Can I visit the site this Sunday?")).toBe("visit");
    expect(commentIntent("Please share brochure")).toBe("details");
    expect(commentIntent("Interested 9876543210")).toBe("interested");
    expect(commentIntent("Nice")).toBe("other");
  });

  it("writes a reply that greets by first name and moves to WhatsApp", () => {
    const r = suggestReply("Price?", "Rohit Sharma", contactLine("+91 98765 43210"));
    expect(r).toMatch(/^Hi Rohit, thank you!/);
    expect(r).toContain("WhatsApp us at +91 98765 43210");
    expect(r).not.toMatch(/₹|lakh/);
  });

  it("works without a name or phone", () => {
    const r = suggestReply("Interested", "", "");
    expect(r).toMatch(/^Thank you!/);
    expect(r).toContain("button on the ad");
    expect(suggestReply("interested", "Amit", contactLine("+91 98765 43210"))).toContain("You can also WhatsApp us at +91 98765 43210.");
  });
});

describe("meta review explanations", () => {
  it("maps Meta policy names to plain fixes", () => {
    expect(explainReview("Discriminatory Practices: Ads must not discriminate").area).toBe("text");
    expect(explainReview("Personal Attributes: Ads must not assert").title).toMatch(/personally/);
    expect(explainReview("Non-Functional Landing Page: The page doesn't load").area).toBe("landing");
    expect(explainReview("Something new").area).toBe("appeal");
    const pol = explainReview("Ads about social issues, elections or politics: Your ad may have been rejected because it mentions politicians. Our policy requires you to become authorised first by confirming your identity");
    expect(pol.title).toMatch(/political/);
    expect(pol.area).toBe("text");
    expect(pol.appealToo).toBe(true);
  });

  it("drops duplicate reasons", () => {
    expect(explainReviews(["Misleading claims: a", "Unrealistic outcomes: b", "Grammar: c"])).toHaveLength(2);
  });
});
