package com.leadorbit.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class HeyGenClientConfigTest {

  @Test
  void reportsUnconfiguredWithoutKey() {
    ObjectMapper mapper = new ObjectMapper();
    assertThat(new HeyGenClient("", mapper).configured()).isFalse();
    assertThat(new HeyGenClient("hg-test-key", mapper).configured()).isTrue();
  }
}
