/**
 * Suggested public replies to comments on property ads. Comments are often Hinglish
 * ("price kitna hai?", "location kahan hai?"), so intent is guessed from common words.
 * Replies never state a price publicly: they move the buyer to WhatsApp or a call, where
 * the dealer can follow up (and LeadOrbit can track the lead).
 */

export type CommentIntent = "price" | "location" | "visit" | "details" | "interested" | "other";

const INTENTS: { intent: CommentIntent; re: RegExp }[] = [
  { intent: "price", re: /\b(price|prices|rate|rates|cost|kitna|kitne|kitni|kimat|keemat|qeemat|budget|emi|lakh|lac|cr|crore)\b|₹|\bpp\b/i },
  { intent: "location", re: /\b(location|loc|where|kaha|kahan|kidhar|address|map|located|area|sector|distance|kitni\s+door)\b/i },
  { intent: "visit", re: /\b(visit|site|dekhna|dekhne|see\s+the|show|tour|sunday|saturday|weekend|aana|aa\s+sakte)\b/i },
  { intent: "details", re: /\b(brochure|details?|detail|info|information|pdf|plan|floor\s*plan|layout|size|sq\s*ft|gaj|amenit)/i },
  { intent: "interested", re: /\b(interested|intrested|interest|call\s+me|contact|number|whatsapp|dm|inbox|msg|message)\b|\b\d{10}\b/i },
];

export function commentIntent(message: string): CommentIntent {
  for (const { intent, re } of INTENTS) if (re.test(message)) return intent;
  return "other";
}

export const INTENT_LABEL: Record<CommentIntent, string> = {
  price: "Asks price",
  location: "Asks location",
  visit: "Wants a visit",
  details: "Wants details",
  interested: "Interested",
  other: "Comment",
};

function firstName(name: string): string {
  const f = (name || "").trim().split(/\s+/)[0] || "";
  return f && /^[\p{L}.'-]+$/u.test(f) ? f : "";
}

/**
 * A ready-to-send public reply.
 *
 * @param contact "WhatsApp us at +91 98765 43210", or "" to point to the ad's button instead
 */
export function suggestReply(message: string, fromName: string, contact: string): string {
  const hi = firstName(fromName) ? `Hi ${firstName(fromName)}, thank you!` : "Thank you!";
  const reach = contact || "Tap the button on the ad and we'll reach you";
  switch (commentIntent(message)) {
    case "price":
      return `${hi} Prices depend on the unit and floor. ${reach} and we'll send the full price list and current offers.`;
    case "location":
      return `${hi} ${reach} and we'll share the exact location pin and nearby landmarks.`;
    case "visit":
      return `${hi} We'd be happy to show you the site. ${reach} to pick a time that suits you.`;
    case "details":
      return `${hi} ${reach} and we'll send the brochure, floor plans and sizes right away.`;
    case "interested":
      return `${hi} Our team will contact you shortly. ${contact ? `You can also ${contact}.` : "Please tap the button on the ad so we can reach you."}`;
    default:
      return `${hi} ${reach} for any details about the project.`;
  }
}

/** "WhatsApp us at +91 98765 43210" from the brand kit phone, or "". */
export function contactLine(phone: string): string {
  return phone.trim() ? `WhatsApp us at ${phone.trim()}` : "";
}
