/**
 * wa.me number: digits only, with country code. A 10-digit Indian mobile (optionally with a leading
 * 0) gets 91. Null unless the result is 10–15 digits. Mirrors LeadStore.normalizeWhatsApp.
 */
export function normalizeWhatsApp(raw: string | null | undefined): string | null {
  if (!raw) return null;
  const t = raw.trim();
  let d = t.replace(/\D/g, "");
  if (t.startsWith("00")) d = d.slice(2);
  if (d.length === 11 && d.startsWith("0")) d = d.slice(1);
  if (d.length === 10 && !t.startsWith("+")) d = "91" + d;
  return d.length >= 10 && d.length <= 15 ? d : null;
}

/** Opens a WhatsApp chat with `number` (wa.me digits), with `text` typed in. */
export function waChatUrl(number: string, text: string): string {
  return `https://wa.me/${number}?text=${encodeURIComponent(text)}`;
}

/** The message a lead sends after submitting the form. */
export function leadChatText(name: string, project: string): string {
  const who = name.trim() ? `Hi, I'm ${name.trim()}.` : "Hi!";
  const what = project.trim() ? ` I just enquired about ${project.trim()}.` : " I just sent an enquiry.";
  return `${who}${what} Please share the details.`;
}
