import { describe, expect, it } from "vitest";
import { leadChatText, normalizeWhatsApp, waChatUrl } from "./whatsapp";

describe("WhatsApp helpers", () => {
  it("normalizes numbers like the server", () => {
    expect(normalizeWhatsApp("98765 43210")).toBe("919876543210");
    expect(normalizeWhatsApp("098765-43210")).toBe("919876543210");
    expect(normalizeWhatsApp("+91 98765 43210")).toBe("919876543210");
    expect(normalizeWhatsApp("0091 98765 43210")).toBe("919876543210");
    expect(normalizeWhatsApp("+65 8123 4567")).toBe("6581234567");
    expect(normalizeWhatsApp("12345")).toBeNull();
    expect(normalizeWhatsApp("")).toBeNull();
  });

  it("builds a wa.me link with the message typed in", () => {
    const text = leadChatText(" Rahul ", "Gilco Flats & Plots");
    expect(text).toBe("Hi, I'm Rahul. I just enquired about Gilco Flats & Plots. Please share the details.");
    expect(waChatUrl("919876543210", text)).toBe(
      "https://wa.me/919876543210?text=Hi%2C%20I'm%20Rahul.%20I%20just%20enquired%20about%20Gilco%20Flats%20%26%20Plots.%20Please%20share%20the%20details.",
    );
    expect(leadChatText("", "")).toBe("Hi! I just sent an enquiry. Please share the details.");
  });
});
