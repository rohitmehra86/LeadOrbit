package com.leadorbit.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class GeminiVideoClientConfigTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void reportsUnconfiguredWithoutKey() {
    assertThat(new GeminiVideoClient("", "gemini-omni-1.2-flash", mapper).configured()).isFalse();
    assertThat(new GeminiVideoClient("  ", "gemini-omni-1.2-flash", mapper).configured()).isFalse();
    assertThat(new GeminiVideoClient("test-key", "gemini-omni-1.2-flash", mapper).configured())
        .isTrue();
  }

  @Test
  void defaultsVideoModelToOmniFlash() {
    assertThat(new GeminiVideoClient("k", "", mapper).model()).isEqualTo("gemini-omni-1.2-flash");
    assertThat(new GeminiVideoClient("k", "gemini-omni-1.2-flash", mapper).model())
        .isEqualTo("gemini-omni-1.2-flash");
  }

  @Test
  void clampsDurationToOmniSupportedRange() {
    assertThat(GeminiVideoClient.clampDuration(0)).isEqualTo(8);
    assertThat(GeminiVideoClient.clampDuration(4)).isEqualTo(4);
    assertThat(GeminiVideoClient.clampDuration(10)).isEqualTo(10);
    assertThat(GeminiVideoClient.clampDuration(20)).isEqualTo(15);
  }

  @Test
  void refusesGenerationWithoutCredentials() {
    GeminiVideoClient client = new GeminiVideoClient("", "gemini-omni-1.2-flash", mapper);
    assertThatThrownBy(() -> client.generateVideo("tour", 8, "9:16", null, null))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("GEMINI_API_KEY");
  }
}
