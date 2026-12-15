package com.leadorbit.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class VideoComposeLeaseTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void sameOwnerAlwaysAllowed() throws Exception {
    var n =
        mapper.readTree(
            "{\"composeLeaseOwner\":\"vcw-abc\",\"composeLeaseUntil\":\"2099-01-01T00:00:00Z\"}");
    assertThat(VideoComposeWorker.leaseAvailable(n, "vcw-abc")).isTrue();
  }

  @Test
  void missingLeaseAllowed() throws Exception {
    assertThat(VideoComposeWorker.leaseAvailable(mapper.readTree("{}"), "vcw-abc")).isTrue();
  }
}
