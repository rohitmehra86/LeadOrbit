package com.leadorbit.store;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AiUsageStore {

  private final JdbcTemplate jdbc;

  public AiUsageStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public void record(
      String orgId,
      String userId,
      String operation,
      String model,
      int promptTokens,
      int completionTokens,
      boolean success,
      String detail) {
    try {
      jdbc.update(
          """
          INSERT INTO lo_ai_usage
            (id, org_id, user_id, operation, model, prompt_tokens, completion_tokens, success, detail)
          VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          UUID.randomUUID().toString(),
          orgId,
          userId,
          operation,
          model,
          promptTokens,
          completionTokens,
          success,
          detail);
    } catch (Exception ignored) {
      // Table may not exist yet on older DBs — do not break AI responses.
    }
  }

  public int countThisMonth(String orgId) {
    try {
      Integer n =
          jdbc.queryForObject(
              """
              SELECT COUNT(*) FROM lo_ai_usage
              WHERE org_id = ?
                AND created_at >= date_trunc('month', CURRENT_TIMESTAMP)
              """,
              Integer.class,
              orgId);
      return n == null ? 0 : n;
    } catch (Exception e) {
      return 0;
    }
  }
}
