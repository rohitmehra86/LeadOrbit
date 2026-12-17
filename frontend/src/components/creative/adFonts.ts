import { Montserrat, Playfair_Display } from "next/font/google";
import type { AdFonts } from "@/lib/adImage";

// Self-hosted by next/font: an elegant serif for project names, a strong sans for prices and
// buttons. These two are among the most common choices in property advertising.
const displayFont = Playfair_Display({ subsets: ["latin"], weight: ["700", "800"], display: "swap" });
const sansFont = Montserrat({ subsets: ["latin"], weight: ["500", "600", "700", "800"], display: "swap" });

/** Fonts drawn on ad images and Reels. */
export const AD_FONTS: AdFonts = { display: displayFont.style.fontFamily, sans: sansFont.style.fontFamily };

/** Canvas can't wait for web fonts by itself: load every weight we draw with. */
export function loadAdFonts(): Promise<unknown> {
  const loads = ["800 80px", "700 40px"].map((w) => document.fonts.load(`${w} ${AD_FONTS.display}`));
  const sans = ["500 30px", "600 30px", "700 30px", "800 60px"].map((w) => document.fonts.load(`${w} ${AD_FONTS.sans}`));
  return Promise.allSettled([...loads, ...sans]);
}
