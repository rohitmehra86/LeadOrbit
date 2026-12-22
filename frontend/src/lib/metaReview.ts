/**
 * Meta's ad review feedback ("Policy name: explanation") turned into plain words: what went
 * wrong, and what to do in LeadOrbit to fix it.
 */

/** Where the fix happens on the campaign page. */
export type ReviewFixArea = "text" | "image" | "landing" | "audience" | "appeal";

export type ReviewExplained = {
  title: string;
  plain: string;
  fix: string;
  area: ReviewFixArea;
  /** Also offer "ask for another review" (often Meta's mistake). */
  appealToo?: boolean;
  /** Meta's own words, for reference. */
  raw: string;
};

type Rule = { re: RegExp; title: string; plain: string; fix: string; area: ReviewFixArea; appealToo?: boolean };

const RULES: Rule[] = [
  {
    re: /social issue|election|politic/i,
    title: "Meta thinks this is a political ad",
    plain:
      "Meta's computer read something in your ad as politics or a social issue. In property ads this is usually words like “government scheme”, “PM Awas Yojana”, “subsidy”, a minister's or party's name, or “affordable housing”. Political ads need a special ID check, so Meta stopped it.",
    fix: "Remove those words from the text and the picture, then save. Meta reviews it again. If there are no such words, ask Meta for another review: a normal property ad is not political.",
    area: "text",
    appealToo: true,
  },
  {
    re: /discriminat|special ad categor|housing/i,
    title: "Wording or audience that could exclude people",
    plain:
      "Property ads must reach everyone fairly. Meta found wording or targeting that could include or exclude people (religion, family status, age, gender…).",
    fix: "Remove phrases about who the home is “for” and keep the audience to the location only. Then save to send it for review again.",
    area: "text",
  },
  {
    re: /personal attribute/i,
    title: "The ad talks about the viewer personally",
    plain: "Lines like “Are you an NRI?” or “Tired of renting?” suggest the ad knows something about the person.",
    fix: "Talk about the property instead, e.g. “NRI-friendly payment plans”.",
    area: "text",
  },
  {
    re: /misleading|unrealistic|false|deceptive|exaggerat|unsubstantiated/i,
    title: "A claim Meta thinks is misleading",
    plain: "Promises like assured returns, “best price”, “100% safe” or prices that don't match the page.",
    fix: "Use facts buyers can check: price, size, location, RERA number. Make the price match your lead page.",
    area: "text",
  },
  {
    re: /financial|investment|credit|loan/i,
    title: "Investment or loan promises",
    plain: "Ads can't promise returns or guaranteed loans.",
    fix: "Remove return or loan promises. “Bank loan available” is fine.",
    area: "text",
  },
  {
    re: /grammar|profan|punctuation|capitali|symbol/i,
    title: "Spelling, symbols or ALL CAPS",
    plain: "Too many symbols, “!!!”, ALL CAPS or rough language lowers trust.",
    fix: "Write normal sentences with one “!” at most.",
    area: "text",
  },
  {
    re: /landing page|destination|broken link|functional|non[- ]?functional|website/i,
    title: "The page the ad opens has a problem",
    plain: "Meta couldn't open your lead page, or it didn't match the ad.",
    fix: "Open your lead page link to check it works, and make sure the project name and price match the ad.",
    area: "landing",
  },
  {
    re: /circumvent|cloak|account|unacceptable business/i,
    title: "Meta flagged the ad account or Page",
    plain: "This is about the account, not the ad itself.",
    fix: "Open Meta's Account Quality page and ask for another review. LeadOrbit can't change this for you.",
    area: "appeal",
  },
  {
    re: /image|video|low quality|disruptive|sensational|text overlay|before.and.after/i,
    title: "The picture or video",
    plain: "Meta didn't accept the image or video: low quality, shocking, or someone else's content.",
    fix: "Use a clear photo or video of your own project, then save.",
    area: "image",
  },
  {
    re: /intellectual|copyright|trademark|third.party/i,
    title: "Content you may not have the rights to",
    plain: "The photo, video, music or logo may belong to someone else.",
    fix: "Use your own project photos or video, then save.",
    area: "image",
  },
];

const APPEAL: Omit<Rule, "re"> = {
  title: "Meta didn't approve the ad",
  plain: "Meta gave a reason we don't recognise. Their words are below.",
  fix: "Change the text or picture as Meta suggests and save, or ask Meta for another review if you think it's a mistake.",
  area: "appeal",
};

export function explainReview(raw: string): ReviewExplained {
  const r = RULES.find((x) => x.re.test(raw)) || APPEAL;
  return { title: r.title, plain: r.plain, fix: r.fix, area: r.area, appealToo: r.appealToo, raw };
}

/** One explanation per distinct reason, in Meta's order. */
export function explainReviews(raws: string[]): ReviewExplained[] {
  const seen = new Set<string>();
  const out: ReviewExplained[] = [];
  for (const raw of raws) {
    const e = explainReview(raw);
    if (seen.has(e.title)) continue;
    seen.add(e.title);
    out.push(e);
  }
  return out;
}

/** Meta's page to request another review for a rejected ad. */
export const ACCOUNT_QUALITY_URL = "https://www.facebook.com/business-support-home/";
