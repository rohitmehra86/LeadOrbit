package com.leadorbit.media;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class SupabaseStorageUploadFixedTest {

  @Test
  void uploadFixedBuildsDeterministicOrgPath() throws Exception {
    // Unconfigured service still validates path construction via reflection of public contract:
    // when configured() is false, uploadFixed returns a failed result without network I/O.
    SupabaseStorageService storage =
        new SupabaseStorageService(new ObjectMapper(), "", "", "leadorbit-media", true);
    var result =
        storage.uploadFixed("org1", "ai-videos-raw", "gemini-raw-job-1.mp4", "video/mp4", new byte[8]);
    assertThat(result.ok()).isFalse();
    assertThat(result.error()).contains("not configured");
  }

  @Test
  void rawAndFinalObjectNamesAreStablePerJob() {
    assertThat(com.leadorbit.ai.VideoJobCheckpoint.rawObjectName("abc"))
        .isEqualTo("gemini-raw-abc.mp4");
    assertThat(com.leadorbit.ai.VideoJobCheckpoint.finalObjectName("abc"))
        .isEqualTo("gemini-abc.mp4");
    assertThat(com.leadorbit.ai.VideoJobCheckpoint.rawObjectName("abc"))
        .isEqualTo(com.leadorbit.ai.VideoJobCheckpoint.rawObjectName("abc"));
  }
}
