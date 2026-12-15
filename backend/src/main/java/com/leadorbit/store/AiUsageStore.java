package com.leadorbit.store;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

@Repository
public class AiUsageStore {

  private static final Logger log = LoggerFactory.getLogger(AiUsageStore.class);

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
        orgId,
        userId,
        operation,
        null,
        model,
        promptTokens,
        completionTokens,
        0,
        0,
        null,
        success,
        detail,
        null,
        null,
        null,
        null);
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
    recordExtended(
        orgId,
        userId,
        feature,
        provider,
        model,
        promptTokens,
        completionTokens,
        imageOps,
        0,
        campaignId,
        success,
        detail,
        estimatedCostUsd,
        null,
        null,
        null);
  }

  /**
   * Idempotent usage write. When {@code idempotencyKey} is set, a second insert for the same
   * org+key is a no-op (prevents duplicate credit/usage deductions on job retries).
   */
  public boolean recordExtended(
      String orgId,
      String userId,
      String feature,
      String provider,
      String model,
      int promptTokens,
      int completionTokens,
      int imageOps,
      int videoOps,
      String campaignId,
      boolean success,
      String detail,
      Double estimatedCostUsd,
      Double actualCostUsd,
      String costSource,
      String idempotencyKey) {
    String id = UUID.randomUUID().toString();
    String safeDetail = redactSensitive(detail);
    try {
      jdbc.update(
          """
          INSERT INTO lo_ai_usage
            (id, org_id, user_id, operation, model, prompt_tokens, completion_tokens, success, detail,
             provider, feature, campaign_id, estimated_cost_usd, image_ops, video_ops,
             actual_cost_usd, cost_source, idempotency_key)
          VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          id,
          orgId,
          userId,
          feature,
          model,
          promptTokens,
          completionTokens,
          success,
          safeDetail,
          provider,
          feature,
          campaignId,
          estimatedCostUsd,
          imageOps,
          videoOps,
          actualCostUsd,
          costSource,
          blank(idempotencyKey));
      return true;
    } catch (DuplicateKeyException dup) {
      log.info(
          "AI usage idempotent skip org={} feature={} keyPresent={}",
          orgId,
          feature,
          idempotencyKey != null && !idempotencyKey.isBlank());
      return false;
    } catch (Exception e) {
      // Fallback for DBs missing new columns
      try {
        jdbc.update(
            """
            INSERT INTO lo_ai_usage
              (id, org_id, user_id, operation, model, prompt_tokens, completion_tokens, success, detail,
               provider, feature, campaign_id, estimated_cost_usd, image_ops)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            id,
            orgId,
            userId,
            feature,
            model,
            promptTokens,
            completionTokens,
            success,
            safeDetail,
            provider,
            feature,
            campaignId,
            estimatedCostUsd,
            imageOps);
        return true;
      } catch (DuplicateKeyException dup2) {
        return false;
      } catch (Exception e2) {
        log.warn("AI usage record failed org={} feature={}", orgId, feature);
        return false;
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

  public int videoOpsThisMonth(String orgId) {
    try {
      Integer n =
          jdbc.queryForObject(
              """
              SELECT COALESCE(SUM(video_ops), 0) FROM lo_ai_usage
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
              SELECT COALESCE(SUM(COALESCE(actual_cost_usd, estimated_cost_usd)), 0) FROM lo_ai_usage
              WHERE org_id = ?
                AND created_at >= date_trunc('month', CURRENT_TIMESTAMP)
              """,
              Double.class,
              orgId);
      return n == null ? 0 : n;
    } catch (Exception e) {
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
      } catch (Exception e2) {
        return 0;
      }
    }
  }

  public Map<String, Object> ensureLimits(String orgId) {
    try {
      jdbc.update(
          """
          INSERT INTO lo_ai_usage_limits (org_id)
          SELECT ? WHERE NOT EXISTS (SELECT 1 FROM lo_ai_usage_limits WHERE org_id = ?)
          """,
          orgId,
          orgId);
    } catch (DuplicateKeyException race) {
      // fine
    }
    try {
      List<Map<String, Object>> rows =
          jdbc.query(
              """
              SELECT monthly_request_limit, monthly_image_limit, monthly_video_limit,
                     monthly_budget_usd, alert_at_percent
              FROM lo_ai_usage_limits WHERE org_id = ?
              """,
              (rs, i) -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("monthlyRequestLimit", rs.getInt("monthly_request_limit"));
                m.put("monthlyImageLimit", rs.getInt("monthly_image_limit"));
                m.put("monthlyVideoLimit", rs.getInt("monthly_video_limit"));
                m.put("monthlyBudgetUsd", rs.getObject("monthly_budget_usd"));
                m.put("alertAtPercent", rs.getInt("alert_at_percent"));
                return m;
              },
              orgId);
      if (!rows.isEmpty()) {
        return rows.get(0);
      }
    } catch (Exception ignored) {
      // column may be missing on older DBs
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
              m.put("monthlyVideoLimit", 10);
              m.put("monthlyBudgetUsd", rs.getObject("monthly_budget_usd"));
              m.put("alertAtPercent", rs.getInt("alert_at_percent"));
              return m;
            },
            orgId);
    return rows.isEmpty()
        ? Map.of(
            "monthlyRequestLimit",
            500,
            "monthlyImageLimit",
            50,
            "monthlyVideoLimit",
            10,
            "alertAtPercent",
            80)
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
    int vidLimit = ((Number) limits.getOrDefault("monthlyVideoLimit", 10)).intValue();
    int used = countThisMonth(orgId);
    int images = imageOpsThisMonth(orgId);
    int videos = videoOpsThisMonth(orgId);
    if (used >= reqLimit) {
      throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "AI monthly request limit reached");
    }
    if (images >= imgLimit) {
      throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "AI monthly image limit reached");
    }
    if (videos >= vidLimit) {
      throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "AI monthly video limit reached");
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
    int videos = videoOpsThisMonth(orgId);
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
                   COALESCE(SUM(estimated_cost_usd),0) AS estimatedCostUsd,
                   COALESCE(SUM(actual_cost_usd),0) AS actualCostUsd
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
              try {
                m.put("actualCostUsd", rs.getDouble("actualCostUsd"));
              } catch (Exception ignored) {
                m.put("actualCostUsd", 0);
              }
              return m;
            },
            orgId);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("requestsThisMonth", used);
    out.put("imagesThisMonth", images);
    out.put("videosThisMonth", videos);
    out.put("estimatedCostUsdThisMonth", spend);
    out.put("limits", limits);
    out.put("alert", reqLimit > 0 && (used * 100.0 / reqLimit) >= alertAt);
    out.put(
        "costNote",
        "estimatedCostUsd is an application estimate; actual_cost_usd is used when the provider reports a charge");
    out.put("byUser", byUser);
    out.put("byProvider", byProvider);
    return out;
  }

  /** Strip API keys and query-bearing media URLs from usage detail text. */
  static String redactSensitive(String detail) {
    if (detail == null) return null;
    String s = detail;
    s = s.replaceAll("(?i)(api[_-]?key|bearer|sk-|hg-)[=:\\s]*\\S+", "$1=[REDACTED]");
    s = s.replaceAll("https?://\\S+", "[url-redacted]");
    if (s.length() > 500) s = s.substring(0, 500) + "…";
    return s;
  }

  private static String blank(String s) {
    return s == null || s.isBlank() ? null : s.trim();
  }
}
