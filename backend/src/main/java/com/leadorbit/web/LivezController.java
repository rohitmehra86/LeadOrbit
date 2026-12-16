package com.leadorbit.web;

import java.util.LinkedHashMap;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Process liveness / readiness.
 *
 * <p>{@code /livez} never touches the DB (Render health check). {@code /readyz} probes JDBC so
 * boot scripts can warm the pool before serving traffic.
 */
@RestController
public class LivezController {

  private final DataSource dataSource;

  public LivezController(@Autowired(required = false) DataSource dataSource) {
    this.dataSource = dataSource;
  }

  @GetMapping({"/livez", "/healthz"})
  public Map<String, Object> livez() {
    Runtime rt = Runtime.getRuntime();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("status", "ok");
    // Lightweight heap snapshot for Free-tier OOM triage (no DB, no secrets).
    body.put("heapUsedMb", (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024));
    body.put("heapTotalMb", rt.totalMemory() / (1024 * 1024));
    body.put("heapMaxMb", rt.maxMemory() / (1024 * 1024));
    return body;
  }

  @GetMapping("/readyz")
  public ResponseEntity<Map<String, Object>> readyz() {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("status", "ok");
    if (dataSource == null) {
      body.put("database", "skipped");
      return ResponseEntity.ok(body);
    }
    try {
      Integer one = new JdbcTemplate(dataSource).queryForObject("SELECT 1", Integer.class);
      body.put("database", "up");
      body.put("ping", one);
      return ResponseEntity.ok(body);
    } catch (Exception e) {
      body.put("status", "degraded");
      body.put("database", "down");
      body.put("detail", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
      // 503 so warm-up loops know to retry without failing the whole process.
      return ResponseEntity.status(503).body(body);
    }
  }
}
