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
    try {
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
    } catch (org.springframework.dao.DuplicateKeyException dup) {
      // Concurrent enqueue with the same idempotency key — return the winner.
      if (idempotencyKey != null && !idempotencyKey.isBlank()) {
        return findByIdempotency(orgId, idempotencyKey)
            .orElseThrow(() -> dup);
      }
      throw dup;
    }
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
    List<AiJob> claimed = new java.util.ArrayList<>();
    for (AiJob j : queued) {
      int n =
          jdbc.update(
              """
              UPDATE lo_ai_jobs SET status = 'processing', started_at = now(), attempts = attempts + 1,
                progress = GREATEST(progress, 10), error_message = NULL, updated_at = now()
              WHERE id = ? AND status = 'queued'
              """,
              j.id());
      if (n == 1) {
        claimed.add(j);
      }
    }
    return claimed;
  }

  /**
   * Re-queue jobs stuck in {@code processing} (crash recovery). Does not invent results.
   *
   * <p>Video jobs that already persisted a raw Gemini object ({@code rawStoragePath} in {@code
   * result_json}) are left in {@code processing} so the compose worker can resume without repeating
   * paid generation.
   */
  public int recoverStuckProcessing(java.time.Duration olderThan) {
    long cutoff = System.currentTimeMillis() - Math.max(60_000L, olderThan.toMillis());
    return jdbc.update(
        """
        UPDATE lo_ai_jobs
        SET status = CASE WHEN attempts >= max_attempts THEN 'failed' ELSE 'queued' END,
            error_message = COALESCE(error_message, 'Recovered stuck processing job'),
            updated_at = now()
        WHERE status = 'processing'
          AND started_at IS NOT NULL
          AND started_at < ?
          AND NOT (
            job_type IN ('video_generate', 'video_compose')
            AND result_json IS NOT NULL
            AND (
              result_json LIKE '%"rawStoragePath"%'
              OR result_json LIKE '%"phase":"composing"%'
              OR result_json LIKE '%"phase":"uploading"%'
            )
          )
        """,
        new java.sql.Timestamp(cutoff));
  }

  /**
   * Video jobs waiting for (or mid) FFmpeg/upload after a durable raw checkpoint. Used by the
   * compose worker after restart and for idle reclaim.
   */
  public List<AiJob> listVideoComposeCandidates(int limit) {
    int lim = Math.min(20, Math.max(1, limit));
    return jdbc.query(
        """
        SELECT id, org_id, user_id, job_type, status, provider, model, idempotency_key, input_json,
               result_json, error_message, progress, attempts, max_attempts, asset_id,
               created_at, started_at, completed_at
        FROM lo_ai_jobs
        WHERE status = 'processing'
          AND job_type IN ('video_generate', 'video_compose')
          AND result_json IS NOT NULL
          AND (
            result_json LIKE '%"phase":"composing"%'
            OR result_json LIKE '%"phase":"uploading"%'
            OR result_json LIKE '%"rawStoragePath"%'
          )
        ORDER BY updated_at ASC
        LIMIT ?
        """,
        (rs, i) -> map(rs),
        lim);
  }

  /** Progress + partial result + heartbeat ({@code updated_at}) while still processing. */
  public void markProgressResult(String id, int progress, String resultJson) {
    jdbc.update(
        """
        UPDATE lo_ai_jobs SET progress = ?, result_json = ?, updated_at = now()
        WHERE id = ? AND status = 'processing'
        """,
        progress,
        resultJson,
        id);
  }

  /**
   * Compare-and-swap on {@code result_json} while {@code processing}. Used to acquire a compose
   * lease without two workers both starting FFmpeg.
   *
   * @param expectedResultJson exact prior {@code result_json} (use {@code "{}"} when blank/null)
   * @return true when this update won the race
   */
  public boolean compareAndSetResultJson(
      String id, String expectedResultJson, int progress, String nextResultJson) {
    String expected =
        expectedResultJson == null || expectedResultJson.isBlank() ? "{}" : expectedResultJson;
    int n =
        jdbc.update(
            """
            UPDATE lo_ai_jobs SET progress = ?, result_json = ?, updated_at = now()
            WHERE id = ? AND status = 'processing'
              AND COALESCE(NULLIF(TRIM(result_json), ''), '{}') = ?
            """,
            progress,
            nextResultJson,
            id,
            expected);
    return n == 1;
  }

  public Optional<AiJob> findAny(String id) {
    List<AiJob> rows =
        jdbc.query(
            """
            SELECT id, org_id, user_id, job_type, status, provider, model, idempotency_key, input_json,
                   result_json, error_message, progress, attempts, max_attempts, asset_id,
                   created_at, started_at, completed_at
            FROM lo_ai_jobs WHERE id = ?
            """,
            (rs, i) -> map(rs),
            id);
    return rows.stream().findFirst();
  }

  public void markProgress(String id, int progress) {
    jdbc.update(
        "UPDATE lo_ai_jobs SET progress = ?, updated_at = now() WHERE id = ?", progress, id);
  }

  /**
   * Completes only while still {@code processing}. Returns false if webhook/poll already finished
   * the job (prevents duplicate assets / paid-side effects).
   */
  public boolean markCompleted(String id, String resultJson) {
    int n =
        jdbc.update(
            """
            UPDATE lo_ai_jobs SET status = 'completed', result_json = ?, progress = 100,
              completed_at = now(), updated_at = now(), error_message = NULL
            WHERE id = ? AND status = 'processing'
            """,
            resultJson,
            id);
    return n == 1;
  }

  /** Links a completed generation job to the persisted creative asset row. */
  public void attachAssetId(String id, String assetId) {
    if (id == null || id.isBlank() || assetId == null || assetId.isBlank()) {
      return;
    }
    jdbc.update(
        "UPDATE lo_ai_jobs SET asset_id = ?, updated_at = now() WHERE id = ?",
        assetId.trim(),
        id);
  }

  /** Store mid-flight provider ids without inventing a completed result. */
  public void markPartialResult(String id, String resultJson) {
    jdbc.update(
        """
        UPDATE lo_ai_jobs SET result_json = ?, updated_at = now()
        WHERE id = ? AND status = 'processing'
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
        WHERE id = ? AND status IN ('processing', 'queued')
        """,
        error,
        id);
  }

  /**
   * Soft requeue while an external provider (e.g. HeyGen) is still rendering. Clears any prior
   * error text and refunds the attempt so long polls do not exhaust {@code max_attempts}.
   */
  public void requeueAwaitingProvider(String id) {
    jdbc.update(
        """
        UPDATE lo_ai_jobs SET status = 'queued', error_message = NULL,
          attempts = GREATEST(attempts - 1, 0), updated_at = now()
        WHERE id = ? AND status = 'processing'
        """,
        id);
  }

  /**
   * Fail a compose-stage job without re-queuing Gemini generation when a raw checkpoint exists.
   * Terminal when attempts exhausted; otherwise returns to {@code processing} wait for worker
   * reclaim only if {@code requeueForCompose} is true (status stays processing with error cleared
   * on next successful lease).
   */
  public void markFailedCompose(String id, String error, String resultJson, boolean terminal) {
    if (terminal) {
      jdbc.update(
          """
          UPDATE lo_ai_jobs SET status = 'failed', error_message = ?, result_json = COALESCE(?, result_json),
            progress = 100, completed_at = now(), updated_at = now()
          WHERE id = ? AND status = 'processing'
          """,
          error,
          resultJson,
          id);
      return;
    }
    jdbc.update(
        """
        UPDATE lo_ai_jobs SET status = CASE WHEN attempts >= max_attempts THEN 'failed' ELSE 'queued' END,
          error_message = ?, result_json = COALESCE(?, result_json),
          progress = CASE WHEN attempts >= max_attempts THEN 100 ELSE progress END,
          updated_at = now()
        WHERE id = ? AND status = 'processing'
        """,
        error,
        resultJson,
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
