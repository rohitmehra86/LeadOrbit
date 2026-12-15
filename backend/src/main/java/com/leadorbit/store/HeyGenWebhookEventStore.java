package com.leadorbit.store;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class HeyGenWebhookEventStore {

  private final JdbcTemplate jdbc;

  public HeyGenWebhookEventStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /** Returns true if this event id is new (and was recorded). False if already processed. */
  public boolean accept(String eventId, String deliveryId, String eventType, String orgId, String jobId, String payloadJson) {
    if (eventId == null || eventId.isBlank()) {
      return false;
    }
    try {
      jdbc.update(
          """
          INSERT INTO lo_heygen_webhook_events
            (event_id, delivery_id, event_type, org_id, job_id, payload_json)
          VALUES (?, ?, ?, ?, ?, ?)
          """,
          eventId,
          deliveryId,
          eventType,
          orgId,
          jobId,
          payloadJson);
      return true;
    } catch (DuplicateKeyException dup) {
      return false;
    }
  }
}
