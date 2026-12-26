const DOMAIN_RE =
  /^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+$/;

/**
 * Extracts and validates an Enterprise SSO company domain from either a bare domain
 * ("company.com") or a work email ("alex@company.com"). Returns null if invalid.
 */
export function extractSsoDomain(raw: string | null | undefined): string | null {
  if (!raw) return null;
  let value = raw.trim().toLowerCase();
  if (!value) return null;

  if (value.includes("@")) {
    const parts = value.split("@");
    if (parts.length !== 2 || !parts[0] || !parts[1]) return null;
    value = parts[1].trim();
  }

  value = value.replace(/^https?:\/\//, "").replace(/\/.*$/, "").trim();
  if (!value || value.length > 253 || !DOMAIN_RE.test(value)) {
    return null;
  }
  return value;
}
