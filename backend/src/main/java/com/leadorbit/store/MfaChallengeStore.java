package com.leadorbit.store;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class MfaChallengeStore {

  private final JdbcTemplate jdbc;

  public MfaChallengeStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public String issue(String userId, Instant expiresAt) {
    String id = UUID.randomUUID().toString();
    jdbc.update(
        "INSERT INTO lo_mfa_challenges (id, user_id, expires_at) VALUES (?, ?, ?)",
        id,
        userId,
        Timestamp.from(expiresAt));
    return id;
  }

  public Optional<String> peek(String challengeId) {
    return jdbc
        .query(
            """
            SELECT user_id FROM lo_mfa_challenges
            WHERE id = ? AND consumed_at IS NULL AND expires_at > CURRENT_TIMESTAMP
            """,
            (rs, i) -> rs.getString(1),
            challengeId)
        .stream()
        .findFirst();
  }

  public Optional<String> consume(String challengeId) {
    Optional<String> userId = peek(challengeId);
    if (userId.isEmpty()) {
      return Optional.empty();
    }
    int updated =
        jdbc.update(
            """
            UPDATE lo_mfa_challenges
            SET consumed_at = CURRENT_TIMESTAMP
            WHERE id = ? AND consumed_at IS NULL AND expires_at > CURRENT_TIMESTAMP
            """,
            challengeId);
    return updated == 1 ? userId : Optional.empty();
  }
}
