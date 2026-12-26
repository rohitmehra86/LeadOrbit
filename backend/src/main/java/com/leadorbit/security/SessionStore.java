package com.leadorbit.security;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class SessionStore {

  private final JdbcTemplate jdbc;

  public SessionStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public void record(String jti, String userId, Instant expiresAt) {
    try {
      jdbc.update(
          """
          INSERT INTO lo_sessions (id, user_id, expires_at, revoked_at)
          VALUES (?, ?, ?, NULL)
          """,
          jti,
          userId,
          Timestamp.from(expiresAt));
    } catch (Exception ignored) {
      // table may be missing on older DBs
    }
  }

  public boolean isActive(String jti) {
    try {
      Integer n =
          jdbc.queryForObject(
              """
              SELECT COUNT(*) FROM lo_sessions
              WHERE id = ? AND revoked_at IS NULL AND expires_at > CURRENT_TIMESTAMP
              """,
              Integer.class,
              jti);
      // If we never recorded sessions (legacy tokens without jti tracking), allow parse-only.
      if (n != null && n > 0) {
        return true;
      }
      Integer any =
          jdbc.queryForObject(
              "SELECT COUNT(*) FROM lo_sessions WHERE id = ?", Integer.class, jti);
      return any == null || any == 0; // unknown jti = legacy token issued before session table
    } catch (Exception e) {
      return true;
    }
  }

  public void revoke(String jti) {
    try {
      jdbc.update(
          "UPDATE lo_sessions SET revoked_at = CURRENT_TIMESTAMP WHERE id = ?", jti);
    } catch (Exception ignored) {
    }
  }

  public void revokeOthersForUser(String userId, String keepJti) {
    try {
      jdbc.update(
          """
          UPDATE lo_sessions SET revoked_at = CURRENT_TIMESTAMP
          WHERE user_id = ? AND revoked_at IS NULL AND id <> ?
          """,
          userId,
          keepJti == null ? "" : keepJti);
    } catch (Exception ignored) {
    }
  }

  public void revokeAllForUser(String userId) {
    try {
      jdbc.update(
          """
          UPDATE lo_sessions SET revoked_at = CURRENT_TIMESTAMP
          WHERE user_id = ? AND revoked_at IS NULL
          """,
          userId);
    } catch (Exception ignored) {
    }
  }

  public static String newJti() {
    return UUID.randomUUID().toString();
  }
}
