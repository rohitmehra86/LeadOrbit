package com.leadorbit.ai;

/**
 * Durable Creative Studio video pipeline stages persisted in {@code lo_ai_jobs.result_json}.
 *
 * <p>Progress values are stage-aware so the UI never freezes at a fake 88% while FFmpeg runs.
 */
public enum VideoPipelinePhase {
  QUEUED(0),
  GENERATING(20),
  COMPOSING(85),
  UPLOADING(93),
  COMPLETED(100),
  FAILED(100);

  private final int defaultProgress;

  VideoPipelinePhase(int defaultProgress) {
    this.defaultProgress = defaultProgress;
  }

  public int defaultProgress() {
    return defaultProgress;
  }

  public String wire() {
    return name().toLowerCase();
  }

  public static VideoPipelinePhase fromWire(String raw) {
    if (raw == null || raw.isBlank()) {
      return QUEUED;
    }
    try {
      return VideoPipelinePhase.valueOf(raw.trim().toUpperCase());
    } catch (IllegalArgumentException e) {
      return QUEUED;
    }
  }

  /** Map Gemini poll 0–100 into the generating band (10–78). */
  public static int generatingProgress(int providerPct) {
    int pct = Math.max(0, Math.min(100, providerPct));
    return 10 + (int) Math.round(pct * 0.68);
  }

  /** Compose heartbeats walk 82 → 91 (monotonic). */
  public static int composingProgress(int tick) {
    return Math.min(91, 82 + Math.max(0, tick));
  }
}
