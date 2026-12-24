export function safeRedirect(raw: string | null | undefined, fallback = "/onboarding") {
  if (!raw) return fallback;
  if (!raw.startsWith("/") || raw.startsWith("//") || raw.includes("://")) return fallback;
  return raw;
}
