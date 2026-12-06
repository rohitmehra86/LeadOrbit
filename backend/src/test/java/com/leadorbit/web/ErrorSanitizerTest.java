package com.leadorbit.web;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ErrorSanitizerTest {

  @Test
  void redactsOpenAiStyleKeys() {
    String out = ErrorSanitizer.sanitize("upstream failed sk-proj-abcdefghijklmnopqrstuvwxyz1234");
    assertFalse(out.contains("sk-proj-"));
    assertTrue(out.contains("[REDACTED_API_KEY]"));
  }

  @Test
  void redactsBearerTokens() {
    String out = ErrorSanitizer.sanitize("Bearer abcdefghijklmnop");
    assertTrue(out.toLowerCase().contains("[redacted]"));
  }

  @Test
  void redactsKeyEqualsValues() {
    String out = ErrorSanitizer.sanitize("api_key=super-secret-value-here");
    assertTrue(out.contains("[REDACTED]"));
    assertFalse(out.contains("super-secret"));
  }
}
