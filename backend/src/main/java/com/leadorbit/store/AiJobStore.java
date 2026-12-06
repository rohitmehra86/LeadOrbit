package com.leadorbit.store;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AiJobStore {

  public record AiJob(
      String id,
      String orgId,
      String userId,
      String jobType,
      String status,
      String provider,
      String model,
      String idempotencyKey,
      String inputJson,
      String resultJson,
      String errorMessage,
      int progress,
      int attempts,
      int maxAttempts,
      String assetId,
      Instant createdAt,
      Instant startedAt,
      Instant completedAt) {}

  private final JdbcTemplate jdbc;

  public AiJobStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public AiJob enqueue(
      String orgId,
      String userId,
      String jobType,
      String provider,
      String model,
      String idempotencyKey,
      String inputJson,
      String assetId) {
    if (idempotencyKey != null && !idempotencyKey.isBlank()) {
      Optional<AiJob> existing = findByIdempotency(orgId, idempotencyKey);
      if (existing.isPresent()) {
        return existing.get();
      }
    }
    String id = UUID.randomUUID().toString();
    jdbc.update(
        """
        INSERT INTO lo_ai_jobs
          (id, org_id, user_id, job_type, status, provider, model, idempotency_key, input_json, asset_id, progress)
        VALUES (?, ?, ?, ?, 'queued', ?, ?, ?, ?, ?, 0)
        """,
        id,
        orgId,
        userId,
        jobType,
        provider,
        model,
        blankToNull(idempotencyKey),
        inputJson == null ? "{}" : inputJson,
        blankToNull(assetId));
    return find(orgId, id).orElseThrow();
  }

  public Optional<AiJob> find(String orgId, String id) {
    List<AiJob> rows =
        jdbc.query(
            """
            SELECT id, org_id, user_id, job_type, status, provider, model, idempotency_key, input_json,
                   result_json, error_message, progress, attempts, max_attempts, asset_id,
                   created_at, started_at, completed_at
            FROM lo_ai_jobs WHERE org_id = ? AND id = ?
            """,
            (rs, i) -> map(rs),
            orgId,
            id);
    return rows.stream().findFirst();
  }

  public Optional<AiJob> findByIdempotency(String orgId, String key) {
    List<AiJob> rows =
        jdbc.query(
            """
            SELECT id, org_id, user_id, job_type, status, provider, model, idempotency_key, input_json,
                   result_json, error_message, progress, attempts, max_attempts, asset_id,
                   created_at, started_at, completed_at
            FROM lo_ai_jobs WHERE org_id = ? AND idempotency_key = ?
            """,
            (rs, i) -> map(rs),
            orgId,
            key);
    return rows.stream().findFirst();
  }

  public List<AiJob> listForOrg(String orgId, int limit) {
    return jdbc.query(
        """
        SELECT id, org_id, user_id, job_type, status, provider, model, idempotency_key, input_json,
               result_json, error_message, progress, attempts, max_attempts, asset_id,
               created_at, started_at, completed_at
        FROM lo_ai_jobs WHERE org_id = ?
        ORDER BY created_at DESC LIMIT ?
        """,
        (rs, i) -> map(rs),
        orgId,
        Math.min(100, Math.max(1, limit)));
  }

  public List<AiJob> claimQueued(int batch) {
    List<AiJob> queued =
        jdbc.query(
            """
            SELECT id, org_id, user_id, job_type, status, provider, model, idempotency_key, input_json,
                   result_json, error_message, progress, attempts, max_attempts, asset_id,
                   created_at, started_at, completed_at
            FROM lo_ai_jobs
            WHERE status = 'queued' AND attempts < max_attempts
            ORDER BY created_at ASC LIMIT ?
            """,
            (rs, i) -> map(rs),
            batch);
    for (AiJob j : queued) {
      jdbc.update(
          """
          UPDATE lo_ai_jobs SET status = 'processing', started_at = now(), attempts = attempts + 1,
            progress = 10, updated_at = now()
          WHERE id = ? AND status = 'queued'
          """,
          j.id());
    }
    return queued;
  }

  public void markProgress(String id, int progress) {
    jdbc.update(
        "UPDATE lo_ai_jobs SET progress = ?, updated_at = now() WHERE id = ?", progress, id);
  }

  public void markCompleted(String id, String resultJson) {
    jdbc.update(
        """
        UPDATE lo_ai_jobs SET status = 'completed', result_json = ?, progress = 100,
          completed_at = now(), updated_at = now(), error_message = NULL
        WHERE id = ?
        """,
        resultJson,
        id);
  }

  public void markFailed(String id, String error) {
    jdbc.update(
        """
        UPDATE lo_ai_jobs SET status = CASE WHEN attempts >= max_attempts THEN 'failed' ELSE 'queued' END,
          error_message = ?, progress = CASE WHEN attempts >= max_attempts THEN 100 ELSE progress END,
          updated_at = now()
        WHERE id = ?
        """,
        error,
        id);
  }

  private AiJob map(java.sql.ResultSet rs) throws java.sql.SQLException {
    return new AiJob(
        rs.getString("id"),
        rs.getString("org_id"),
        rs.getString("user_id"),
        rs.getString("job_type"),
        rs.getString("status"),
        rs.getString("provider"),
        rs.getString("model"),
        rs.getString("idempotency_key"),
        rs.getString("input_json"),
        rs.getString("result_json"),
        rs.getString("error_message"),
        rs.getInt("progress"),
        rs.getInt("attempts"),
        rs.getInt("max_attempts"),
        rs.getString("asset_id"),
        ts(rs.getTimestamp("created_at")),
        ts(rs.getTimestamp("started_at")),
        ts(rs.getTimestamp("completed_at")));
  }

  private static Instant ts(Timestamp t) {
    return t == null ? null : t.toInstant();
  }

  private static String blankToNull(String v) {
    return v == null || v.isBlank() ? null : v.trim();
  }
}
