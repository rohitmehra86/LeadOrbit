import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "./api";
import {
  computePollDelayMs,
  isCloudflareChallengePayload,
  isTerminalJobStatus,
  pollFailureShouldFailJob,
  startJobPoller,
} from "./jobPoll";

vi.mock("./api", async () => {
  const actual = await vi.importActual<typeof import("./api")>("./api");
  return {
    ...actual,
    api: vi.fn(),
  };
});

import { api } from "./api";

const apiMock = api as unknown as ReturnType<typeof vi.fn>;

describe("jobPoll helpers", () => {
  it("recognizes terminal statuses", () => {
    expect(isTerminalJobStatus("completed")).toBe(true);
    expect(isTerminalJobStatus("failed")).toBe(true);
    expect(isTerminalJobStatus("processing")).toBe(false);
  });

  it("detects Cloudflare HTML challenge bodies on 429", () => {
    const html =
      "<!DOCTYPE html><html><title>Just a moment...</title><body>cloudflare</body></html>";
    expect(isCloudflareChallengePayload(429, html, "text/html")).toBe(true);
    expect(
      isCloudflareChallengePayload(429, '{"title":"Too Many Requests"}', "application/json"),
    ).toBe(false);
  });

  it("honors Retry-After over exponential backoff", () => {
    expect(
      computePollDelayMs({
        attempt: 5,
        baseMs: 3000,
        maxMs: 60_000,
        retryAfterSeconds: 12,
        random: () => 0.5,
      }),
    ).toBe(12_000);
  });

  it("applies exponential backoff with jitter bounds", () => {
    const delay = computePollDelayMs({
      attempt: 2,
      baseMs: 3000,
      maxMs: 60_000,
      random: () => 0.5,
    });
    // 3000 * 2^2 = 12000, zero jitter at 0.5
    expect(delay).toBe(12_000);
  });

  it("never treats poll transport failures as job failures", () => {
    expect(
      pollFailureShouldFailJob(
        new ApiError(429, "Edge challenge", "Just a moment...", {}, { cloudflareChallenge: true }),
      ),
    ).toBe(false);
  });
});

describe("startJobPoller", () => {
  beforeEach(() => {
    vi.useFakeTimers();
    apiMock.mockReset();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it("stops polling after successful completed job", async () => {
    apiMock
      .mockResolvedValueOnce({ id: "j1", status: "processing", progress: 50 })
      .mockResolvedValueOnce({ id: "j1", status: "completed", progress: 100, resultJson: "{}" });

    const seen: string[] = [];
    const stop = startJobPoller({
      path: "/api/v1/orgs/o/creative-studio/videos/jobs/j1",
      token: "t",
      baseMs: 1000,
      maxMs: 5000,
      onJob: (j) => seen.push(j.status),
    });

    await vi.advanceTimersByTimeAsync(0);
    await Promise.resolve();
    expect(seen).toEqual(["processing"]);

    // baseMs with up to ±25% jitter → wait past the upper bound
    await vi.advanceTimersByTimeAsync(2000);
    await Promise.resolve();
    await vi.advanceTimersByTimeAsync(0);
    await Promise.resolve();
    expect(seen).toEqual(["processing", "completed"]);
    expect(apiMock).toHaveBeenCalledTimes(2);

    await vi.advanceTimersByTimeAsync(5000);
    expect(apiMock).toHaveBeenCalledTimes(2);
    stop();
  });

  it("backs off on HTTP 429 Cloudflare challenge without failing the job", async () => {
    apiMock
      .mockRejectedValueOnce(
        new ApiError(
          429,
          "Edge challenge",
          "Edge protection challenged this request",
          {},
          { retryAfterSeconds: 2, cloudflareChallenge: true },
        ),
      )
      .mockResolvedValueOnce({ id: "j1", status: "processing", progress: 88 });

    const statuses: string[] = [];
    const transient: number[] = [];
    const stop = startJobPoller({
      path: "/api/v1/orgs/o/creative-studio/videos/jobs/j1",
      token: "t",
      baseMs: 1000,
      maxMs: 10_000,
      onJob: (j) => statuses.push(j.status),
      onTransientError: (e) => transient.push(e.status),
    });

    await vi.advanceTimersByTimeAsync(0);
    await Promise.resolve();
    expect(statuses).toEqual([]);
    expect(transient).toEqual([429]);
    expect(pollFailureShouldFailJob(transient)).toBe(false);

    await vi.advanceTimersByTimeAsync(2000);
    await Promise.resolve();
    expect(statuses).toEqual(["processing"]);
    stop();
  });

  it("skips overlapping polls while a request is in flight", async () => {
    let resolveFirst!: (v: unknown) => void;
    const first = new Promise((r) => {
      resolveFirst = r;
    });
    apiMock.mockReturnValueOnce(first).mockResolvedValueOnce({
      id: "j1",
      status: "completed",
      progress: 100,
    });

    const seen: string[] = [];
    const stop = startJobPoller({
      path: "/api/v1/orgs/o/creative-studio/videos/jobs/j1",
      token: "t",
      baseMs: 100,
      onJob: (j) => seen.push(j.status),
    });

    await vi.advanceTimersByTimeAsync(0);
    // Still in flight — timer re-entry should not start a second api() call
    await vi.advanceTimersByTimeAsync(500);
    expect(apiMock).toHaveBeenCalledTimes(1);

    resolveFirst({ id: "j1", status: "processing", progress: 10 });
    await Promise.resolve();
    await vi.advanceTimersByTimeAsync(100);
    await Promise.resolve();
    expect(seen).toContain("processing");
    stop();
  });
});
