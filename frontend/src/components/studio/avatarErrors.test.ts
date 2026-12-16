import { describe, expect, it } from "vitest";

// Keep in sync with CreatorsWorkspace.formatAvatarJobError
function formatAvatarJobError(message: string): string {
  if (/insufficient.?credit|HTTP 402/i.test(message)) {
    return "HeyGen has no API credits left. Top up API credits in the HeyGen dashboard, then click Provision avatar again.";
  }
  if (/authentication failed|HTTP 401|HTTP 403/i.test(message)) {
    return "HeyGen rejected the API key. Check HEYGEN_API_KEY on Render, then Provision avatar again.";
  }
  if (/voice_id is required|no default voice|voiceId is required/i.test(message)) {
    return "This photo avatar needs a Voice ID. Pick a HeyGen voice below, save it on the creator, then generate again.";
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

  it("maps missing voice_id clearly", () => {
    expect(
      formatAvatarJobError(
        "voice_id is required: this avatar has no default voice configured.",
      ),
    ).toMatch(/needs a Voice ID/i);
  });

  it("passes through unrelated errors", () => {
    expect(formatAvatarJobError("timeout")).toBe("timeout");
  });
});
