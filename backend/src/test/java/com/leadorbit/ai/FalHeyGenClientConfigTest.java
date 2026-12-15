package com.leadorbit.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class FalHeyGenClientConfigTest {

  @Test
  void clientsReportUnconfiguredWithoutKeys() {
    ObjectMapper mapper = new ObjectMapper();
    assertThat(new FalAiClient("", mapper).configured()).isFalse();
    assertThat(new FalAiClient("  ", mapper).configured()).isFalse();
    assertThat(new FalAiClient("fal-test-key", mapper).configured()).isTrue();
    assertThat(new HeyGenClient("", mapper).configured()).isFalse();
    assertThat(new HeyGenClient("hg-test-key", mapper).configured()).isTrue();
  }
}
