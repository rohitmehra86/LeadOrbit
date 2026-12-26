import { describe, expect, it } from "vitest";
import { extractSsoDomain } from "./ssoDomain";

describe("extractSsoDomain", () => {
  it("normalizes bare domains and subdomains", () => {
    expect(extractSsoDomain("company.com")).toBe("company.com");
    expect(extractSsoDomain("  Skyline.Realty.Co.In  ")).toBe("skyline.realty.co.in");
    expect(extractSsoDomain("https://corp.leadorbit.io/login")).toBe("corp.leadorbit.io");
  });

  it("extracts the domain part from work email addresses", () => {
    expect(extractSsoDomain("rohit@skyline-properties.com")).toBe("skyline-properties.com");
  });

  it("rejects empty, malformed, single-label, and unsafe inputs", () => {
    expect(extractSsoDomain("")).toBeNull();
    expect(extractSsoDomain("   ")).toBeNull();
    expect(extractSsoDomain("localhost")).toBeNull();
    expect(extractSsoDomain("@company.com")).toBeNull();
    expect(extractSsoDomain("a@b@company.com")).toBeNull();
    expect(extractSsoDomain("bad domain.com")).toBeNull();
    expect(extractSsoDomain("-invalid.com")).toBeNull();
  });
});
