package com.leadorbit.store;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class MetaWebhookEventStore {

  public static final String RECEIVED = "RECEIVED";
  public static final String PROCESSING = "PROCESSING";
  public static final String SUCCEEDED = "SUCCEEDED";
  public static final String FAILED = "FAILED";
  public static final String RETRY_PENDING = "RETRY_PENDING";

  public record Event(
      String id,
      String leadgenId,
      String status,
      String orgId,
      String pageId,
      String formId,
      int attemptCount,
      int maxAttempts,
      Instant nextAttemptAt,
      String lastError,
      String payloadJson) {}

  private final JdbcTemplate jdbc;

  public MetaWebhookEventStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Durably accept a webhook delivery. Returns empty if already SUCCEEDED; otherwise the event to
   * process (new RECEIVED or reclaimable FAILED/RETRY_PENDING).
   */
  @Transactional
  public Optional<Event> acceptDelivery(
      String leadgenId, String pageId, String formId, String payloadJson) {
    Optional<Event> existing = findByLeadgenId(leadgenId);
    if (existing.isPresent()) {
      Event e = existing.get();
      if (SUCCEEDED.equals(e.status()) || PROCESSING.equals(e.status())) {
        return Optional.empty();
      }
      if (FAILED.equals(e.status()) || RETRY_PENDING.equals(e.status()) || RECEIVED.equals(e.status())) {
        jdbc.update(
            """
            UPDATE lo_meta_webhook_events
            SET status = ?, page_id = COALESCE(?, page_id), form_id = COALESCE(?, form_id),
                payload_json = COALESCE(?, payload_json), next_attempt_at = ?,
                updated_at = CURRENT_TIMESTAMP
            WHERE leadgen_id = ? AND status IN (?, ?, ?)
            """,
            RECEIVED,
            pageId,
            formId,
            payloadJson,
            Timestamp.from(Instant.now()),
            leadgenId,
            FAILED,
            RETRY_PENDING,
            RECEIVED);
        return findByLeadgenId(leadgenId);
      }
      return Optional.empty();
    }
    String id = UUID.randomUUID().toString();
    try {
      jdbc.update(
          """
          INSERT INTO lo_meta_webhook_events
            (id, leadgen_id, status, page_id, form_id, attempt_count, max_attempts,
             next_attempt_at, payload_json, created_at, updated_at)
          VALUES (?, ?, ?, ?, ?, 0, 8, ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
          """,
          id,
          leadgenId,
          RECEIVED,
          pageId,
          formId,
          Timestamp.from(Instant.now()),
          payloadJson);
      return findByLeadgenId(leadgenId);
    } catch (DuplicateKeyException e) {
      return acceptDelivery(leadgenId, pageId, formId, payloadJson);
    } catch (Exception e) {
      // H2 may throw different unique violation
      if (e.getMessage() != null && e.getMessage().toLowerCase().contains("unique")) {
        return acceptDelivery(leadgenId, pageId, formId, payloadJson);
      }
      throw e;
    }
  }

  @Transactional
  public boolean markProcessing(String leadgenId) {
    int n =
        jdbc.update(
            """
            UPDATE lo_meta_webhook_events
            SET status = ?, processing_started_at = CURRENT_TIMESTAMP,
                attempt_count = attempt_count + 1, updated_at = CURRENT_TIMESTAMP
            WHERE leadgen_id = ? AND status IN (?, ?, ?)
            """,
            PROCESSING,
            leadgenId,
            RECEIVED,
            RETRY_PENDING,
            FAILED);
    return n > 0;
  }

  public void markSucceeded(String leadgenId, String orgId) {
    jdbc.update(
        """
        UPDATE lo_meta_webhook_events
        SET status = ?, org_id = ?, succeeded_at = CURRENT_TIMESTAMP,
            last_error = NULL, updated_at = CURRENT_TIMESTAMP
        WHERE leadgen_id = ?
        """,
        SUCCEEDED,
        orgId,
        leadgenId);
  }

  public void markRetryOrFailed(String leadgenId, String error) {
    Optional<Event> e = findByLeadgenId(leadgenId);
    if (e.isEmpty()) return;
    Event ev = e.get();
    String safe =
        error == null
            ? "processing failed"
            : error.substring(0, Math.min(error.length(), 1500));
    if (ev.attemptCount() >= ev.maxAttempts()) {
      jdbc.update(
          """
          UPDATE lo_meta_webhook_events
          SET status = ?, last_error = ?, updated_at = CURRENT_TIMESTAMP
          WHERE leadgen_id = ?
          """,
          FAILED,
          safe,
          leadgenId);
      return;
    }
    long backoffSec = Math.min(3600, (long) Math.pow(2, Math.min(ev.attemptCount(), 8)) * 15L);
    jdbc.update(
        """
        UPDATE lo_meta_webhook_events
        SET status = ?, last_error = ?, next_attempt_at = ?, updated_at = CURRENT_TIMESTAMP
        WHERE leadgen_id = ?
        """,
        RETRY_PENDING,
        safe,
        Timestamp.from(Instant.now().plus(backoffSec, ChronoUnit.SECONDS)),
        leadgenId);
  }

  /** Recover stuck PROCESSING older than staleAfter. */
  public int recoverAbandoned(DurationLike staleAfter) {
    Timestamp cutoff = Timestamp.from(Instant.now().minus(staleAfter.seconds(), ChronoUnit.SECONDS));
    return jdbc.update(
        """
        UPDATE lo_meta_webhook_events
        SET status = ?, next_attempt_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP,
            last_error = COALESCE(last_error, 'abandoned processing recovered')
        WHERE status = ? AND processing_started_at IS NOT NULL AND processing_started_at < ?
        """,
        RETRY_PENDING,
        PROCESSING,
        cutoff);
  }

  public List<Event> claimDue(int limit) {
    List<Event> due =
        jdbc.query(
            """
            SELECT id, leadgen_id, status, org_id, page_id, form_id, attempt_count, max_attempts,
                   next_attempt_at, last_error, payload_json
            FROM lo_meta_webhook_events
            WHERE status IN (?, ?)
              AND (next_attempt_at IS NULL OR next_attempt_at <= CURRENT_TIMESTAMP)
            ORDER BY created_at ASC
            """,
            (rs, i) -> map(rs),
            RECEIVED,
            RETRY_PENDING);
    return due.size() <= limit ? due : due.subList(0, limit);
  }

  public Optional<Event> findByLeadgenId(String leadgenId) {
    return jdbc
        .query(
            """
            SELECT id, leadgen_id, status, org_id, page_id, form_id, attempt_count, max_attempts,
                   next_attempt_at, last_error, payload_json
            FROM lo_meta_webhook_events WHERE leadgen_id = ?
            """,
            (rs, i) -> map(rs),
            leadgenId)
        .stream()
        .findFirst();
  }

  private static Event map(java.sql.ResultSet rs) throws java.sql.SQLException {
    Timestamp next = rs.getTimestamp("next_attempt_at");
    return new Event(
        rs.getString("id"),
        rs.getString("leadgen_id"),
        rs.getString("status"),
        rs.getString("org_id"),
        rs.getString("page_id"),
        rs.getString("form_id"),
        rs.getInt("attempt_count"),
        rs.getInt("max_attempts"),
        next == null ? null : next.toInstant(),
        rs.getString("last_error"),
        rs.getString("payload_json"));
  }

  public record DurationLike(long seconds) {
    public static DurationLike ofMinutes(long m) {
      return new DurationLike(m * 60);
    }
  }
}
