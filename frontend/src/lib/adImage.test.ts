import { describe, expect, it } from "vitest";
import {
  AD_LAYOUTS,
  adTextFor,
  applyTextEdits,
  designsToTest,
  luminance,
  parseTextEdits,
  paletteFromPixels,
  planNormalize,
  suggestDesigns,
  unreadableMessage,
} from "./adImage";
import { defaultBrief, type WizardBrief } from "./campaignWizard";

const MB = 1024 * 1024;

describe("planNormalize", () => {
  it("leaves a normal JPG alone", () => {
    const p = planNormalize({ type: "image/jpeg", name: "site.jpg", size: 2 * MB }, 1080, 1350);
    expect(p.reencode).toBe(false);
    expect(p.notes).toEqual([]);
  });

  it("converts WebP and iPhone photos to JPG and says so", () => {
    expect(planNormalize({ type: "image/webp", name: "a.webp", size: MB }, 1200, 1200)).toMatchObject({
      reencode: true,
      notes: ["Converted your WebP photo to JPG."],
    });
    expect(planNormalize({ type: "", name: "IMG_1.HEIC", size: MB }, 3024, 4032).notes[0]).toMatch(/iPhone/);
  });

  it("shrinks huge photos and heavy files", () => {
    const p = planNormalize({ type: "image/jpeg", name: "a.jpg", size: 2 * MB }, 6000, 4000);
    expect(p).toMatchObject({ reencode: true, width: 2560, height: 1707 });
    expect(planNormalize({ type: "image/png", name: "a.png", size: 12 * MB }, 2000, 2000).reencode).toBe(true);
  });

  it("adds soft edges to panoramas and very tall screenshots instead of hard crops", () => {
    const wide = planNormalize({ type: "image/jpeg", name: "pano.jpg", size: MB }, 2400, 800);
    expect(wide.canvasWidth).toBe(2400);
    expect(wide.canvasHeight).toBe(Math.round(2400 / 1.91));
    const tall = planNormalize({ type: "image/png", name: "shot.png", size: MB }, 1080, 2400);
    expect(tall.canvasWidth).toBe(Math.round(2400 * (9 / 16)));
    expect(tall.notes.join(" ")).toMatch(/very tall/);
  });
});

describe("unreadableMessage", () => {
  it("gives iPhone users a fix they can do on the phone", () => {
    expect(unreadableMessage({ type: "image/heic", name: "IMG_1.heic" })).toMatch(/WhatsApp/);
  });
});

function flat(over: Partial<WizardBrief> = {}): WizardBrief {
  return {
    ...defaultBrief(),
    ptype: "Flat",
    project: "Dev state",
    developer: "Miro Developer",
    sizes: ["2 BHK", "3 BHK"],
    price: "45",
    priceHigh: "70",
    city: "Kharar",
    rera: "PBRERA-SAS80-PR0001",
    leadDestination: "whatsapp",
    ...over,
  };
}

describe("adTextFor", () => {
  it("uses only what the user entered", () => {
    expect(adTextFor(flat())).toEqual({
      headline: "",
      unit: "2 & 3 BHK Flats",
      project: "Dev state",
      developer: "by Miro Developer",
      price: "From ₹45 lakh",
      location: "Kharar",
      cta: "Chat on WhatsApp for price & brochure",
      rera: "RERA: PBRERA-SAS80-PR0001",
      offer: "",
      highlights: [],
    });
  });

  it("leaves out missing details instead of showing zeros", () => {
    const t = adTextFor(flat({ price: "", priceHigh: "", developer: "", rera: "", city: "" }));
    expect(t.price).toBe("");
    expect(t.developer).toBe("");
    expect(t.rera).toBe("");
    expect(t.location).toBe("");
  });

  it("matches the button text to where leads go", () => {
    expect(adTextFor(flat(), "instant_form").cta).toMatch(/Sign up/);
    expect(adTextFor(flat(), "website").cta).toMatch(/site visit/);
  });

  it("shows plot rates per gaj", () => {
    const t = adTextFor(flat({ ptype: "Plot", sizes: ["150 gaj", "200 gaj"], rateFrom: "30000", rateTo: "35000" }));
    expect(t.price).toBe("From ₹30,000 per gaj");
    expect(t.unit).toMatch(/gaj Plots/);
  });

  it("adds the dealer's offer and up to 3 ticked features", () => {
    const t = adTextFor(flat({ offer: "Booking open", feats: ["Gated society", "Parking", "Park and gym", "Lift"] }));
    expect(t.offer).toBe("Booking open");
    expect(t.highlights).toEqual(["Gated society", "Parking", "Park and gym"]);
  });

  it("shortens very long names so they fit the image", () => {
    expect(adTextFor(flat({ project: "A".repeat(60) })).project.length).toBeLessThanOrEqual(26);
  });
});

describe("image text from the campaign, with the user's edits", () => {
  const base = adTextFor(flat({ feats: ["Gated society", "Parking"] }), "whatsapp", {
    headline: "2 & 3 BHK Flats in Kharar: Visit Today",
  });

  it("puts the headline of the chosen ad text on the image", () => {
    expect(base.headline).toBe("2 & 3 BHK Flats in Kharar: Visit Today");
  });

  it("keeps campaign text where the user changed nothing", () => {
    expect(applyTextEdits(base, undefined)).toEqual(base);
    expect(applyTextEdits(base, {})).toEqual(base);
  });

  it("uses the user's text, and hides a line they cleared", () => {
    const t = applyTextEdits(base, { headline: "Last 10 flats left!", price: "", cta: "WhatsApp us now" });
    expect(t.headline).toBe("Last 10 flats left!");
    expect(t.price).toBe("");
    expect(t.cta).toBe("WhatsApp us now");
    expect(t.project).toBe("Dev state");
  });

  it("cleans feature edits: no blanks, at most 3, short enough to fit", () => {
    const t = applyTextEdits(base, { highlights: ["", "Lift", "Club house", "Pool", "Gym"] });
    expect(t.highlights).toEqual(["Lift", "Club house", "Pool"]);
    expect(applyTextEdits(base, { highlights: ["x".repeat(50)] }).highlights[0].length).toBeLessThanOrEqual(22);
  });

  it("restores saved edits from a draft and drops junk", () => {
    expect(parseTextEdits({ headline: "Hi", price: 5, evil: "x", highlights: ["A", 3] })).toEqual({
      headline: "Hi",
      highlights: ["A"],
    });
    expect(parseTextEdits(null)).toBeUndefined();
    expect(parseTextEdits({})).toBeUndefined();
  });
});

describe("suggestDesigns", () => {
  it("offers six designs using all five layouts, each layout in a different colour", () => {
    const d = suggestDesigns("Dev state|site.jpg", true);
    expect(d).toHaveLength(6);
    expect(new Set(d.slice(0, 5).map((x) => x.layout))).toEqual(new Set(AD_LAYOUTS));
    expect(new Set(d.map((x) => `${x.layout}/${x.palette}`)).size).toBe(6);
    expect(d.some((x) => x.palette === "photo")).toBe(true);
  });

  it("never uses photo colours without a photo", () => {
    expect(suggestDesigns("Dev state|drawing", false).some((x) => x.palette === "photo")).toBe(false);
  });

  it("gives different campaigns, and More designs, a different set", () => {
    const key = (s: string, r = 0) => JSON.stringify(suggestDesigns(s, true, r));
    const seeds = ["Dev state|a.jpg", "VRS Greens|b.jpg", "Sky Homes|c.jpg", "Palm Villas|d.jpg"];
    expect(new Set(seeds.map((s) => key(s))).size).toBeGreaterThan(1);
    expect(key(seeds[0], 0)).not.toBe(key(seeds[0], 1));
    expect(key(seeds[0])).toBe(key(seeds[0])); // stable for the same campaign
  });
});

describe("paletteFromPixels", () => {
  it("takes the accent from the photo's strongest colour and keeps text readable", () => {
    const green: [number, number, number][] = Array.from({ length: 200 }, () => [40, 160, 70]);
    const p = paletteFromPixels(green);
    const n = parseInt(p.accent.slice(1), 16);
    const [r, g, b] = [(n >> 16) & 255, (n >> 8) & 255, n & 255];
    expect(g).toBeGreaterThan(r);
    expect(g).toBeGreaterThan(b);
    expect(luminance(p.bg)).toBeLessThan(0.05); // dark background for white text
  });

  it("falls back to gold on a grey photo", () => {
    const grey: [number, number, number][] = Array.from({ length: 200 }, () => [128, 128, 128]);
    const n = parseInt(paletteFromPixels(grey).accent.slice(1), 16);
    expect((n >> 16) & 255).toBeGreaterThan(n & 255); // warm: more red than blue
  });
});

describe("designsToTest", () => {
  it("keeps the user's pick first and adds designs with other layouts", () => {
    const s = suggestDesigns("Dev state|a.jpg", true, 0);
    const chosen = s[2];
    const out = designsToTest(chosen, s);
    expect(out).toHaveLength(3);
    expect(out[0]).toEqual(chosen);
    expect(new Set(out.map((d) => d.layout)).size).toBe(3);
  });

  it("can send just one", () => {
    const s = suggestDesigns("x", false, 0);
    expect(designsToTest(s[0], s, 1)).toEqual([s[0]]);
  });
});
