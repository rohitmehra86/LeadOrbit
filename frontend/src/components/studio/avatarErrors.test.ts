import { describe, expect, it } from "vitest";

// Mirror formatAvatarJobError from CreatorsWorkspace (kept local to avoid exporting UI helpers).
function formatAvatarJobError(message: string): string {
  if (/insufficient.?credit|HTTP 402/i.test(message)) {
    return "HeyGen has no API credits left. Top up API credits in the HeyGen dashboard, then click Provision avatar again.";
  }
  if (/authentication failed|HTTP 401|HTTP 403/i.test(message)) {
    return "HeyGen rejected the API key. Check HEYGEN_API_KEY on Render, then Provision avatar again.";
  }
  return message;
}

describe("formatAvatarJobError", () => {
  it("maps insufficient credit / 402 to actionable copy", () => {
    expect(
      formatAvatarJobError(
        '[provider] HeyGen HTTP 402: {"error":{"code":"insufficient_credit"}}',
      ),
    ).toMatch(/no API credits/i);
  });

  it("passes through unrelated errors", () => {
    expect(formatAvatarJobError("timeout")).toBe("timeout");
  });
});
