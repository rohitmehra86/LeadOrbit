package com.leadorbit.store;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Saved Meta results per org (JSON text), so pages don't wait for Facebook on every view. A
 * database without the table yet (migration not applied) behaves as an empty cache: pages then
 * read Meta live, as before.
 */
@Repository
public class MetaCacheStore {

  private static final Logger log = LoggerFactory.getLogger(MetaCacheStore.class);

  public record Entry(String payload, Instant fetchedAt) {}

  private final JdbcTemplate jdbc;

  public MetaCacheStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public Optional<Entry> get(String orgId, String key) {
    try {
      List<Entry> rows =
          jdbc.query(
              "SELECT payload, fetched_at FROM lo_meta_cache WHERE org_id = ? AND cache_key = ?",
              (rs, i) -> new Entry(rs.getString("payload"), rs.getTimestamp("fetched_at").toInstant()),
              orgId,
              key);
      return rows.stream().findFirst();
    } catch (DataAccessException e) {
      log.debug("meta cache unreadable: {}", e.getMostSpecificCause().getMessage());
      return Optional.empty();
    }
  }

  public void put(String orgId, String key, String payload, Instant fetchedAt) {
    try {
      var at = java.sql.Timestamp.from(fetchedAt);
      int n =
          jdbc.update(
              "UPDATE lo_meta_cache SET payload = ?, fetched_at = ? WHERE org_id = ? AND cache_key = ?",
              payload,
              at,
              orgId,
              key);
      if (n == 0) {
        jdbc.update(
            "INSERT INTO lo_meta_cache (org_id, cache_key, payload, fetched_at) VALUES (?, ?, ?, ?)",
            orgId,
            key,
            payload,
            at);
      }
    } catch (DataAccessException e) {
      log.debug("meta cache not saved: {}", e.getMostSpecificCause().getMessage());
    }
  }

  /** Removes the given keys for an org (after an edit, pause or delete). */
  public void remove(String orgId, String... keys) {
    try {
      for (String key : keys) {
        jdbc.update("DELETE FROM lo_meta_cache WHERE org_id = ? AND cache_key = ?", orgId, key);
      }
    } catch (DataAccessException e) {
      log.debug("meta cache not cleared: {}", e.getMostSpecificCause().getMessage());
    }
  }
}
