import { describe, expect, it } from "vitest";
import { EMPTY_BRAND, brandLine, displayPhone, fitLogo, hasBrand } from "./brand";

describe("brand kit helpers", () => {
  it("formats Indian mobile numbers and keeps others as typed", () => {
    expect(displayPhone("9876543210")).toBe("+91 98765 43210");
    expect(displayPhone("+91-98765-43210")).toBe("+91 98765 43210");
    expect(displayPhone("09876543210")).toBe("+91 98765 43210");
    expect(displayPhone(" 0172 2701234 ")).toBe("0172 2701234");
  });

  it("builds the ad line from name and phone, honouring the phone switch", () => {
    const b = { ...EMPTY_BRAND, businessName: "Raj Property", phone: "9876543210" };
    expect(brandLine(b)).toBe("Raj Property  ·  +91 98765 43210");
    expect(brandLine({ ...b, showPhone: false })).toBe("Raj Property");
    expect(brandLine({ ...b, businessName: "" })).toBe("+91 98765 43210");
    expect(brandLine(null)).toBe("");
  });

  it("knows when there is anything to show", () => {
    expect(hasBrand(EMPTY_BRAND)).toBe(false);
    expect(hasBrand({ ...EMPTY_BRAND, phone: "9876543210", showPhone: false })).toBe(false);
    expect(hasBrand({ ...EMPTY_BRAND, logoData: "data:image/png;base64,AAAA" })).toBe(true);
  });

  it("fits a logo in a box keeping its shape", () => {
    expect(fitLogo(1000, 500, 512, 512)).toEqual({ w: 512, h: 256 });
    expect(fitLogo(200, 400, 512, 512)).toEqual({ w: 256, h: 512 });
    expect(fitLogo(0, 10, 512, 512)).toEqual({ w: 0, h: 0 });
  });
});
