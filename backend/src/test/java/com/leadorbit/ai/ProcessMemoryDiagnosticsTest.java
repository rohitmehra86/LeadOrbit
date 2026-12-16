package com.leadorbit.ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Regression guard for Free-tier 512 MB hosts: JVM max heap must stay well under the cgroup so
 * Node + native + optional FFmpeg have headroom. Unit tests cannot prove container RSS; this
 * asserts the running test JVM reports a finite max heap and that diagnostics do not throw.
 */
class ProcessMemoryDiagnosticsTest {

  @Test
  void logStageDoesNotThrowAndHeapIsFinite() {
    ProcessMemoryDiagnostics.logStage("unit-test");
    long maxMb = Runtime.getRuntime().maxMemory() / (1024 * 1024);
    assertThat(maxMb).isGreaterThan(16);
    // Document the Free-tier policy target (not enforced in all CI JVMs):
    // production sets MaxRAMPercentage=40 on a 512 MB instance (~200 MB heap).
    assertThat(maxMb).isLessThan(16_384);
  }
}
