package com.leadorbit.store;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AuthTokenStore {

  public record AuthToken(
      String id,
      String userId,
      String purpose,
      String orgId,
      String role,
      String email,
      Instant expiresAt) {}

  private final JdbcTemplate jdbc;

  public AuthTokenStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public static String hash(String raw) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(md.digest(raw.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  public String issue(
      String userId, String purpose, Instant expiresAt, String orgId, String role, String email) {
    String raw = UUID.randomUUID().toString().replace("-", "") + UUID.randomUUID();
    String id = UUID.randomUUID().toString();
    jdbc.update(
        """
        INSERT INTO lo_auth_tokens
          (id, user_id, token_hash, purpose, org_id, role, email, expires_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        """,
        id,
        userId,
        hash(raw),
        purpose,
        orgId,
        role,
        email,
        java.sql.Timestamp.from(expiresAt));
    return raw;
  }

  public Optional<AuthToken> peek(String raw, String purpose) {
    String tokenHash = hash(raw);
    return jdbc.query(
        """
        SELECT id, user_id, purpose, org_id, role, email, expires_at
        FROM lo_auth_tokens
        WHERE token_hash = ? AND purpose = ? AND consumed_at IS NULL
          AND expires_at > CURRENT_TIMESTAMP
        """,
        (rs, i) -> new AuthToken(
            rs.getString("id"), rs.getString("user_id"), rs.getString("purpose"),
            rs.getString("org_id"), rs.getString("role"), rs.getString("email"),
            rs.getTimestamp("expires_at").toInstant()),
        tokenHash, purpose).stream().findFirst();
  }

  public void revokeHash(String tokenHash, String purpose) {
    jdbc.update("""
      UPDATE lo_auth_tokens SET consumed_at = CURRENT_TIMESTAMP
      WHERE token_hash = ? AND purpose = ? AND consumed_at IS NULL
      """, tokenHash, purpose);
  }

  public Optional<AuthToken> consume(String raw, String purpose) {
    String tokenHash = hash(raw);
    var rows =
        jdbc.query(
            """
            SELECT id, user_id, purpose, org_id, role, email, expires_at
            FROM lo_auth_tokens
            WHERE token_hash = ? AND purpose = ? AND consumed_at IS NULL
            """,
            (rs, i) ->
                new AuthToken(
                    rs.getString("id"),
                    rs.getString("user_id"),
                    rs.getString("purpose"),
                    rs.getString("org_id"),
                    rs.getString("role"),
                    rs.getString("email"),
                    rs.getTimestamp("expires_at").toInstant()),
            tokenHash,
            purpose);
    if (rows.isEmpty()) {
      return Optional.empty();
    }
    AuthToken t = rows.get(0);
    if (t.expiresAt().isBefore(Instant.now())) {
      return Optional.empty();
    }
    int updated =
        jdbc.update(
            "UPDATE lo_auth_tokens SET consumed_at = CURRENT_TIMESTAMP WHERE id = ? AND consumed_at IS NULL",
            t.id());
    if (updated != 1) {
      return Optional.empty();
    }
    return Optional.of(t);
  }
}
