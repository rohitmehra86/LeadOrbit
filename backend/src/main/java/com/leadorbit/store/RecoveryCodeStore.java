package com.leadorbit.store;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class RecoveryCodeStore {

  public record CodeRow(String id, String hash) {}

  private final JdbcTemplate jdbc;

  public RecoveryCodeStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Transactional
  public void replaceAll(String userId, List<String> hashes) {
    jdbc.update("DELETE FROM lo_mfa_recovery_codes WHERE user_id = ?", userId);
    for (String hash : hashes) {
      jdbc.update(
          "INSERT INTO lo_mfa_recovery_codes (id, user_id, code_hash) VALUES (?, ?, ?)",
          UUID.randomUUID().toString(),
          userId,
          hash);
    }
  }

  public List<CodeRow> unused(String userId) {
    try {
      return jdbc.query(
          """
          SELECT id, code_hash FROM lo_mfa_recovery_codes
          WHERE user_id = ? AND used_at IS NULL
          """,
          (rs, i) -> new CodeRow(rs.getString("id"), rs.getString("code_hash")),
          userId);
    } catch (Exception e) {
      return List.of();
    }
  }

  public int unusedCount(String userId) {
    return unused(userId).size();
  }

  public boolean markUsed(String id) {
    return jdbc.update(
            "UPDATE lo_mfa_recovery_codes SET used_at = CURRENT_TIMESTAMP WHERE id = ? AND used_at IS NULL",
            id)
        == 1;
  }

  public void deleteAll(String userId) {
    try {
      jdbc.update("DELETE FROM lo_mfa_recovery_codes WHERE user_id = ?", userId);
    } catch (Exception ignored) {
    }
  }
}
