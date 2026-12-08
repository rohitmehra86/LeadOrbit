package com.leadorbit.store;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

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
    recordExtended(
        orgId, userId, operation, null, model, promptTokens, completionTokens, 0, null, success, detail, null);
  }

  public void recordExtended(
      String orgId,
      String userId,
      String feature,
      String provider,
      String model,
      int promptTokens,
      int completionTokens,
      int imageOps,
      String campaignId,
      boolean success,
      String detail,
      Double estimatedCostUsd) {
    try {
      jdbc.update(
          """
          INSERT INTO lo_ai_usage
            (id, org_id, user_id, operation, model, prompt_tokens, completion_tokens, success, detail,
             provider, feature, campaign_id, estimated_cost_usd, image_ops)
          VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          UUID.randomUUID().toString(),
          orgId,
          userId,
          feature,
          model,
          promptTokens,
          completionTokens,
          success,
          detail,
          provider,
          feature,
          campaignId,
          estimatedCostUsd,
          imageOps);
    } catch (Exception ignored) {
      // Older DBs without extended columns — fall back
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
            feature,
            model,
            promptTokens,
            completionTokens,
            success,
            detail);
      } catch (Exception ignored2) {
        // do not break AI responses
      }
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

  public int imageOpsThisMonth(String orgId) {
    try {
      Integer n =
          jdbc.queryForObject(
              """
              SELECT COALESCE(SUM(image_ops), 0) FROM lo_ai_usage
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

  public double estimatedSpendThisMonth(String orgId) {
    try {
      Double n =
          jdbc.queryForObject(
              """
              SELECT COALESCE(SUM(estimated_cost_usd), 0) FROM lo_ai_usage
              WHERE org_id = ?
                AND created_at >= date_trunc('month', CURRENT_TIMESTAMP)
              """,
              Double.class,
              orgId);
      return n == null ? 0 : n;
    } catch (Exception e) {
      return 0;
    }
  }

  public Map<String, Object> ensureLimits(String orgId) {
    // Portable "insert if missing" (H2 in local dev rejects ON CONFLICT ... DO NOTHING).
    try {
      jdbc.update(
          """
          INSERT INTO lo_ai_usage_limits (org_id)
          SELECT ? WHERE NOT EXISTS (SELECT 1 FROM lo_ai_usage_limits WHERE org_id = ?)
          """,
          orgId,
          orgId);
    } catch (org.springframework.dao.DuplicateKeyException race) {
      // Another request created the row first: fine.
    }
    List<Map<String, Object>> rows =
        jdbc.query(
            """
            SELECT monthly_request_limit, monthly_image_limit, monthly_budget_usd, alert_at_percent
            FROM lo_ai_usage_limits WHERE org_id = ?
            """,
            (rs, i) -> {
              Map<String, Object> m = new LinkedHashMap<>();
              m.put("monthlyRequestLimit", rs.getInt("monthly_request_limit"));
              m.put("monthlyImageLimit", rs.getInt("monthly_image_limit"));
              m.put("monthlyBudgetUsd", rs.getObject("monthly_budget_usd"));
              m.put("alertAtPercent", rs.getInt("alert_at_percent"));
              return m;
            },
            orgId);
    return rows.isEmpty()
        ? Map.of("monthlyRequestLimit", 500, "monthlyImageLimit", 50, "alertAtPercent", 80)
        : rows.get(0);
  }

  public void updateLimits(
      String orgId, int requestLimit, int imageLimit, Double budgetUsd, int alertAt) {
    ensureLimits(orgId);
    jdbc.update(
        """
        UPDATE lo_ai_usage_limits SET
          monthly_request_limit = ?, monthly_image_limit = ?, monthly_budget_usd = ?,
          alert_at_percent = ?, updated_at = now()
        WHERE org_id = ?
        """,
        requestLimit,
        imageLimit,
        budgetUsd,
        alertAt,
        orgId);
  }

  public void assertWithinLimits(String orgId) {
    Map<String, Object> limits = ensureLimits(orgId);
    int reqLimit = ((Number) limits.getOrDefault("monthlyRequestLimit", 500)).intValue();
    int imgLimit = ((Number) limits.getOrDefault("monthlyImageLimit", 50)).intValue();
    int used = countThisMonth(orgId);
    int images = imageOpsThisMonth(orgId);
    if (used >= reqLimit) {
      throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "AI monthly request limit reached");
    }
    if (images >= imgLimit) {
      throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "AI monthly image limit reached");
    }
    Object budget = limits.get("monthlyBudgetUsd");
    if (budget instanceof Number n && n.doubleValue() > 0) {
      if (estimatedSpendThisMonth(orgId) >= n.doubleValue()) {
        throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "AI monthly budget limit reached");
      }
    }
  }

  public Map<String, Object> orgReport(String orgId) {
    Map<String, Object> limits = ensureLimits(orgId);
    int used = countThisMonth(orgId);
    int images = imageOpsThisMonth(orgId);
    double spend = estimatedSpendThisMonth(orgId);
    int reqLimit = ((Number) limits.getOrDefault("monthlyRequestLimit", 500)).intValue();
    int alertAt = ((Number) limits.getOrDefault("alertAtPercent", 80)).intValue();
    List<Map<String, Object>> byUser =
        jdbc.query(
            """
            SELECT user_id AS "userId", COUNT(*) AS requests,
                   COALESCE(SUM(image_ops),0) AS images,
                   COALESCE(SUM(estimated_cost_usd),0) AS estimatedCostUsd
            FROM lo_ai_usage
            WHERE org_id = ? AND created_at >= date_trunc('month', CURRENT_TIMESTAMP)
            GROUP BY user_id
            ORDER BY requests DESC
            """,
            (rs, i) -> {
              Map<String, Object> m = new LinkedHashMap<>();
              m.put("userId", rs.getString("userId"));
              m.put("requests", rs.getInt("requests"));
              m.put("images", rs.getInt("images"));
              m.put("estimatedCostUsd", rs.getDouble("estimatedCostUsd"));
              return m;
            },
            orgId);
    List<Map<String, Object>> byProvider =
        jdbc.query(
            """
            SELECT COALESCE(provider, 'unknown') AS provider, COUNT(*) AS requests,
                   COALESCE(SUM(estimated_cost_usd),0) AS estimatedCostUsd
            FROM lo_ai_usage
            WHERE org_id = ? AND created_at >= date_trunc('month', CURRENT_TIMESTAMP)
            GROUP BY COALESCE(provider, 'unknown')
            ORDER BY requests DESC
            """,
            (rs, i) -> {
              Map<String, Object> m = new LinkedHashMap<>();
              m.put("provider", rs.getString("provider"));
              m.put("requests", rs.getInt("requests"));
              m.put("estimatedCostUsd", rs.getDouble("estimatedCostUsd"));
              return m;
            },
            orgId);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("requestsThisMonth", used);
    out.put("imagesThisMonth", images);
    out.put("estimatedCostUsdThisMonth", spend);
    out.put("limits", limits);
    out.put("alert", reqLimit > 0 && (used * 100.0 / reqLimit) >= alertAt);
    out.put("costNote", "estimatedCostUsd is an application estimate — not the provider invoice");
    out.put("byUser", byUser);
    out.put("byProvider", byProvider);
    return out;
  }
}
