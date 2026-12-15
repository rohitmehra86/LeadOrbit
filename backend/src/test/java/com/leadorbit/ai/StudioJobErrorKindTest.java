package com.leadorbit.ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class StudioJobErrorKindTest {

  @Test
  void classifiesProviderFfmpegStorageDatabaseInfra() {
    assertThat(StudioJobErrorKind.classify(StudioJobException.provider("Gemini 402")))
        .isEqualTo(StudioJobErrorKind.PROVIDER);
    assertThat(StudioJobErrorKind.classify(new IllegalStateException("ffmpeg timed out")))
        .isEqualTo(StudioJobErrorKind.FFMPEG);
    assertThat(StudioJobErrorKind.classify(new IllegalStateException("Supabase upload failed")))
        .isEqualTo(StudioJobErrorKind.STORAGE);
    assertThat(
            StudioJobErrorKind.classify(
                new RuntimeException("HikariPool connection is not available")))
        .isEqualTo(StudioJobErrorKind.DATABASE);
    assertThat(
            StudioJobErrorKind.classify(new RuntimeException("503 hibernate-wake-error from Render")))
        .isEqualTo(StudioJobErrorKind.INFRA);
  }
}

class VideoPipelinePhaseTest {

  @Test
  void generatingProgressStaysBelowComposeBand() {
    assertThat(VideoPipelinePhase.generatingProgress(0)).isEqualTo(10);
    assertThat(VideoPipelinePhase.generatingProgress(100)).isLessThan(82);
    assertThat(VideoPipelinePhase.composingProgress(0)).isEqualTo(82);
    assertThat(VideoPipelinePhase.composingProgress(20)).isEqualTo(91);
  }
}
