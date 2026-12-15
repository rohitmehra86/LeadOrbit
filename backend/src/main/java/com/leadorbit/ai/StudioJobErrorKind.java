package com.leadorbit.ai;

/** Classified failure kinds for Creative Studio jobs (surfaced to the UI). */
public enum StudioJobErrorKind {
  PROVIDER,
  FFMPEG,
  DATABASE,
  STORAGE,
  INFRA,
  UNKNOWN;

  public String wire() {
    return name().toLowerCase();
  }

  public static StudioJobErrorKind fromWire(String raw) {
    if (raw == null || raw.isBlank()) {
      return UNKNOWN;
    }
    try {
      return StudioJobErrorKind.valueOf(raw.trim().toUpperCase());
    } catch (IllegalArgumentException e) {
      return UNKNOWN;
    }
  }

  public static StudioJobErrorKind classify(Throwable t) {
    if (t == null) {
      return UNKNOWN;
    }
    if (t instanceof StudioJobException sje) {
      return sje.kind();
    }
    String msg = t.getMessage() == null ? "" : t.getMessage().toLowerCase();
    String cn = t.getClass().getName().toLowerCase();
    if (msg.contains("ffmpeg") || msg.contains("compose timed out") || msg.contains("compose cancelled")) {
      return FFMPEG;
    }
    if (msg.contains("gemini")
        || msg.contains("openai")
        || msg.contains("heygen")
        || msg.contains("provider")
        || msg.contains("api key")
        || msg.contains("quota")
        || msg.contains("402")
        || msg.contains("429")) {
      return PROVIDER;
    }
    if (msg.contains("supabase")
        || msg.contains("storage")
        || msg.contains("upload failed")
        || msg.contains("download failed")) {
      return STORAGE;
    }
    if (cn.contains("jdbc")
        || cn.contains("sql")
        || msg.contains("database")
        || msg.contains("connection is not available")
        || msg.contains("hikari")) {
      return DATABASE;
    }
    if (msg.contains("hibernate-wake")
        || msg.contains("503")
        || msg.contains("502")
        || msg.contains("render")
        || msg.contains("infrastructure")) {
      return INFRA;
    }
    Throwable cause = t.getCause();
    if (cause != null && cause != t) {
      return classify(cause);
    }
    return UNKNOWN;
  }
}
