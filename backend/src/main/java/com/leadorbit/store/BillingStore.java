package com.leadorbit.store;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class BillingStore {

  private final JdbcTemplate jdbc;

  public BillingStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public List<Map<String, Object>> listPlans() {
    try {
      return jdbc.query(
          """
          SELECT id, code, name, price_monthly_paise, price_yearly_paise,
                 max_users, max_leads_month, max_campaigns, max_ai_generations_month, max_storage_mb
          FROM lo_plans WHERE active = TRUE ORDER BY price_monthly_paise
          """,
          (rs, i) ->
              Map.of(
                  "id", rs.getString("id"),
                  "code", rs.getString("code"),
                  "name", rs.getString("name"),
                  "priceMonthlyPaise", rs.getInt("price_monthly_paise"),
                  "priceYearlyPaise", rs.getInt("price_yearly_paise"),
                  "maxUsers", rs.getInt("max_users"),
                  "maxLeadsMonth", rs.getInt("max_leads_month"),
                  "maxCampaigns", rs.getInt("max_campaigns"),
                  "maxAiGenerationsMonth", rs.getInt("max_ai_generations_month"),
                  "maxStorageMb", rs.getInt("max_storage_mb")));
    } catch (Exception e) {
      return List.of();
    }
  }

  public Optional<Map<String, Object>> subscriptionForOrg(String orgId) {
    try {
      return jdbc
          .query(
              """
              SELECT s.id, s.org_id, s.plan_id, s.status, s.billing_cycle, s.provider,
                     p.code AS plan_code, p.name AS plan_name,
                     p.max_users, p.max_leads_month, p.max_campaigns, p.max_ai_generations_month
              FROM lo_subscriptions s
              JOIN lo_plans p ON p.id = s.plan_id
              WHERE s.org_id = ?
              """,
              (rs, i) -> {
                Map<String, Object> m = new java.util.LinkedHashMap<>();
                m.put("id", rs.getString("id"));
                m.put("orgId", rs.getString("org_id"));
                m.put("planId", rs.getString("plan_id"));
                m.put("status", rs.getString("status"));
                m.put("billingCycle", rs.getString("billing_cycle"));
                m.put("provider", rs.getString("provider"));
                m.put("planCode", rs.getString("plan_code"));
                m.put("planName", rs.getString("plan_name"));
                m.put("maxUsers", rs.getInt("max_users"));
                m.put("maxLeadsMonth", rs.getInt("max_leads_month"));
                m.put("maxCampaigns", rs.getInt("max_campaigns"));
                m.put("maxAiGenerationsMonth", rs.getInt("max_ai_generations_month"));
                return m;
              },
              orgId)
          .stream()
          .findFirst();
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  public Map<String, Object> ensureTrial(String orgId) {
    var existing = subscriptionForOrg(orgId);
    if (existing.isPresent()) {
      return existing.get();
    }
    String id = UUID.randomUUID().toString();
    try {
      java.sql.Timestamp trialEnd =
          java.sql.Timestamp.from(java.time.Instant.now().plus(14, java.time.temporal.ChronoUnit.DAYS));
      jdbc.update(
          """
          INSERT INTO lo_subscriptions
            (id, org_id, plan_id, status, billing_cycle, trial_ends_at, provider)
          VALUES (?, ?, 'plan_starter', 'trialing', 'monthly', ?, 'none')
          """,
          id,
          orgId,
          trialEnd);
    } catch (Exception ignored) {
      // older schema
    }
    return subscriptionForOrg(orgId).orElse(Map.of("status", "trialing", "planCode", "starter"));
  }

  /**
   * Records an intent to checkout. Does NOT mark payment successful — provider webhook required.
   */
  public Map<String, Object> beginCheckout(String orgId, String planCode, String cycle) {
    ensureTrial(orgId);
    String planId =
        jdbc
            .query(
                "SELECT id FROM lo_plans WHERE code = ?",
                (rs, i) -> rs.getString("id"),
                planCode)
            .stream()
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("Unknown plan"));
    jdbc.update(
        """
        UPDATE lo_subscriptions
        SET plan_id = ?, billing_cycle = ?, status = 'pending_payment',
            provider = COALESCE(provider, 'none'), updated_at = CURRENT_TIMESTAMP
        WHERE org_id = ?
        """,
        planId,
        cycle == null ? "monthly" : cycle,
        orgId);
    return Map.of(
        "status",
        "pending_payment",
        "planCode",
        planCode,
        "billingCycle",
        cycle == null ? "monthly" : cycle,
        "note",
        "Payment provider webhook required — subscription is NOT active until verified");
  }

  public int planAmountPaise(String planCode, String cycle) {
    try {
      return jdbc
          .query(
              """
              SELECT price_monthly_paise, price_yearly_paise FROM lo_plans WHERE code = ?
              """,
              (rs, i) ->
                  "yearly".equalsIgnoreCase(cycle)
                      ? rs.getInt("price_yearly_paise")
                      : rs.getInt("price_monthly_paise"),
              planCode)
          .stream()
          .findFirst()
          .orElseThrow(() -> new IllegalArgumentException("Unknown plan"));
    } catch (IllegalArgumentException e) {
      throw e;
    } catch (Exception e) {
      throw new IllegalArgumentException("Unknown plan");
    }
  }

  public void activatePaid(
      String orgId, String planCode, String cycle, String provider, String providerSubscriptionId) {
    ensureTrial(orgId);
    String planId =
        jdbc
            .query("SELECT id FROM lo_plans WHERE code = ?", (rs, i) -> rs.getString("id"), planCode)
            .stream()
            .findFirst()
            .orElse("plan_growth");
    java.sql.Timestamp periodEnd =
        java.sql.Timestamp.from(
            java.time.Instant.now()
                .plus(
                    "yearly".equalsIgnoreCase(cycle) ? 365 : 30,
                    java.time.temporal.ChronoUnit.DAYS));
    jdbc.update(
        """
        UPDATE lo_subscriptions
        SET plan_id = ?, billing_cycle = ?, status = 'active', provider = ?,
            provider_subscription_id = ?, current_period_end = ?, updated_at = CURRENT_TIMESTAMP
        WHERE org_id = ?
        """,
        planId,
        cycle == null ? "monthly" : cycle,
        provider,
        providerSubscriptionId,
        periodEnd,
        orgId);
  }

  public void markPastDue(String orgId) {
    jdbc.update(
        """
        UPDATE lo_subscriptions SET status = 'past_due', updated_at = CURRENT_TIMESTAMP
        WHERE org_id = ?
        """,
        orgId);
  }

  public void cancel(String orgId) {
    jdbc.update(
        """
        UPDATE lo_subscriptions SET status = 'canceled', updated_at = CURRENT_TIMESTAMP
        WHERE org_id = ?
        """,
        orgId);
  }

  public void markPending(
      String orgId, String planCode, String cycle, String provider, String providerSessionId) {
    beginCheckout(orgId, planCode, cycle);
    jdbc.update(
        """
        UPDATE lo_subscriptions
        SET provider = ?, provider_subscription_id = ?, updated_at = CURRENT_TIMESTAMP
        WHERE org_id = ?
        """,
        provider,
        providerSessionId,
        orgId);
  }
}
