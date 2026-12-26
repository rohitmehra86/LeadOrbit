const AUTH_LOOP_PATHS = new Set(["/login", "/logout", "/signup", "/register"]);

/**
 * Validates a post-auth redirect target strictly to same-origin relative paths.
 * Rejects protocol-relative URLs (//...), absolute URLs (http(s)://...), backslash tricks
 * (/\evil.com, \/evil.com), control characters, and auth redirect loops.
 */
export function safeRedirect(raw: string | null | undefined, fallback = "/onboarding"): string {
  if (!raw) return fallback;
  const trimmed = raw.trim();
  if (!trimmed) return fallback;
  if (/[\u0000-\u001f\u007f]/.test(trimmed)) return fallback;
  if (trimmed.includes("\\")) return fallback;
  if (!trimmed.startsWith("/") || trimmed.startsWith("//") || trimmed.includes("://")) {
    return fallback;
  }

  try {
    const parsed = new URL(trimmed, "https://leadorbit.invalid");
    if (parsed.origin !== "https://leadorbit.invalid") return fallback;
    if (!parsed.pathname.startsWith("/") || parsed.pathname.startsWith("//")) return fallback;
    if (AUTH_LOOP_PATHS.has(parsed.pathname.toLowerCase())) return fallback;
    return `${parsed.pathname}${parsed.search}${parsed.hash}`;
  } catch {
    return fallback;
  }
}

export function resolveWorkspacePath(
  organizations: Array<{ orgId: string }>,
  preferredOrgId?: string | null,
): string {
  if (!organizations || organizations.length === 0) return "/onboarding";
  const matched = preferredOrgId
    ? organizations.find((o) => o.orgId === preferredOrgId)
    : undefined;
  const target = matched ?? organizations[0];
  return target ? `/app/${target.orgId}/dashboard` : "/onboarding";
}
