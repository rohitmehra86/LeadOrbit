package com.leadorbit.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Lightweight heap diagnostics for 512 MB Free-tier operations. Never logs secrets, URLs, or PII.
 */
public final class ProcessMemoryDiagnostics {

  private static final Logger log = LoggerFactory.getLogger(ProcessMemoryDiagnostics.class);

  private ProcessMemoryDiagnostics() {}

  public static void logStage(String stage) {
    Runtime rt = Runtime.getRuntime();
    long used = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
    long heap = rt.totalMemory() / (1024 * 1024);
    long max = rt.maxMemory() / (1024 * 1024);
    log.info("mem stage={} usedHeapMb={} totalHeapMb={} maxHeapMb={}", stage, used, heap, max);
  }
}
