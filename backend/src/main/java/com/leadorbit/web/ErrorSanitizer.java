package com.leadorbit.web;

import java.util.regex.Pattern;

/** Strips secrets and credential-shaped tokens from messages returned to clients or logs. */
public final class ErrorSanitizer {

  private static final Pattern BEARER =
      Pattern.compile("(?i)(bearer\\s+)[A-Za-z0-9._\\-]{8,}");
  private static final Pattern SK =
      Pattern.compile("(?i)\\b(sk-[A-Za-z0-9_\\-]{8,}|sk-proj-[A-Za-z0-9_\\-]{8,})");
  private static final Pattern KEY_EQ =
      Pattern.compile(
          "(?i)(api[_-]?key|access[_-]?token|authorization|password|secret)\\s*[=:]\\s*['\"]?[^\\s'\",}]+");
  private static final Pattern LONG_TOKEN =
      Pattern.compile("\\b[A-Za-z0-9_\\-]{40,}\\b");

  private ErrorSanitizer() {}

  public static String sanitize(String message) {
    if (message == null || message.isBlank()) {
      return "Unexpected error";
    }
    String out = BEARER.matcher(message).replaceAll("$1[REDACTED]");
    out = SK.matcher(out).replaceAll("[REDACTED_API_KEY]");
    out = KEY_EQ.matcher(out).replaceAll("$1=[REDACTED]");
    out = LONG_TOKEN.matcher(out).replaceAll("[REDACTED]");
    if (out.length() > 500) {
      out = out.substring(0, 500) + "…";
    }
    return out;
  }
}
