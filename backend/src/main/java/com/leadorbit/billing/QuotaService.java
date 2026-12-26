package com.leadorbit.billing;

import com.leadorbit.store.AiUsageStore;
import com.leadorbit.store.BillingStore;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.UserStore;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class QuotaService {

  private final BillingStore billing;
  private final UserStore users;
  private final LeadStore leads;
  private final AiUsageStore aiUsage;
  private final JdbcTemplate jdbc;

  public QuotaService(
      BillingStore billing,
      UserStore users,
      LeadStore leads,
      AiUsageStore aiUsage,
      JdbcTemplate jdbc) {
    this.billing = billing;
    this.users = users;
    this.leads = leads;
    this.aiUsage = aiUsage;
    this.jdbc = jdbc;
  }

  public Map<String, Object> snapshot(String orgId) {
    var sub = billing.ensureTrial(orgId);
    return Map.of(
        "subscription",
        sub,
        "users",
        users.listOrgMembers(orgId).size(),
        "leads",
        leads.listLeads(orgId).size(),
        "campaigns",
        campaignCount(orgId),
        "activeCampaigns",
        activeCampaignCount(orgId),
        "aiGenerationsThisMonth",
        aiUsage.countThisMonth(orgId),
        "status",
        String.valueOf(sub.getOrDefault("status", "trialing")));
  }

  public void assertCanAddUser(String orgId) {
    assertCanAddUser(orgId, 0);
  }

  /** Includes pending organization invitations so a bulk invite cannot reserve more seats than the plan allows. */
  public void assertCanAddUser(String orgId, int pendingInvitations) {
    var sub = billing.ensureTrial(orgId);
    assertNotPastDue(sub);
    int max = intOf(sub.get("maxUsers"), 3);
    int occupied = users.listOrgMembers(orgId).size() + Math.max(0, pendingInvitations);
    if (occupied >= max) {
      throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED, "User quota exceeded for plan");
    }
  }

  public void assertCanAddLead(String orgId) {
    var sub = billing.ensureTrial(orgId);
    assertNotPastDue(sub);
    int max = intOf(sub.get("maxLeadsMonth"), 100);
    if (leads.listLeads(orgId).size() >= max) {
      throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED, "Lead quota exceeded for plan");
    }
  }

  public void assertCanLaunchCampaign(String orgId) {
    var sub = billing.ensureTrial(orgId);
    assertNotPastDue(sub);
    int max = intOf(sub.get("maxCampaigns"), 3);
    // Only ACTIVE Meta campaigns consume the "active" quota. Wizard publishes as PAUSED,
    // so counting every lo_meta_launch_plans row blocked staging orgs after a few tests.
    int active = activeCampaignCount(orgId);
    if (active >= max) {
      throw new ResponseStatusException(
          HttpStatus.PAYMENT_REQUIRED,
          "Active campaign quota exceeded for plan ("
              + active
              + "/"
              + max
              + "). Pause or archive an active campaign, or upgrade your plan.");
    }
  }

  /** Used when flipping PAUSED → ACTIVE (explicit activation). */
  public void assertCanActivateCampaign(String orgId) {
    assertCanLaunchCampaign(orgId);
  }

  public void assertCanUseAi(String orgId) {
    var sub = billing.ensureTrial(orgId);
    assertNotPastDue(sub);
    int max = intOf(sub.get("maxAiGenerationsMonth"), 50);
    if (aiUsage.countThisMonth(orgId) >= max) {
      throw new ResponseStatusException(
          HttpStatus.PAYMENT_REQUIRED, "AI generation quota exceeded for plan");
    }
  }

  private void assertNotPastDue(Map<String, Object> sub) {
    String status = String.valueOf(sub.getOrDefault("status", "trialing"));
    if ("canceled".equals(status) || "past_due".equals(status)) {
      throw new ResponseStatusException(
          HttpStatus.PAYMENT_REQUIRED, "Subscription inactive: " + status);
    }
  }

  private int campaignCount(String orgId) {
    try {
      Integer c =
          jdbc.queryForObject(
              """
              SELECT COUNT(*) FROM lo_meta_launch_plans
              WHERE org_id = ?
                AND meta_campaign_id IS NOT NULL
                AND TRIM(meta_campaign_id) <> ''
              """,
              Integer.class,
              orgId);
      return c == null ? 0 : c;
    } catch (Exception e) {
      return 0;
    }
  }

  private int activeCampaignCount(String orgId) {
    try {
      Integer c =
          jdbc.queryForObject(
              """
              SELECT COUNT(*) FROM lo_meta_launch_plans
              WHERE org_id = ?
                AND meta_campaign_id IS NOT NULL
                AND TRIM(meta_campaign_id) <> ''
                AND LOWER(TRIM(status)) IN ('active')
              """,
              Integer.class,
              orgId);
      return c == null ? 0 : c;
    } catch (Exception e) {
      return 0;
    }
  }

  private static int intOf(Object v, int fallback) {
    if (v instanceof Number n) {
      return n.intValue();
    }
    try {
      return Integer.parseInt(String.valueOf(v));
    } catch (Exception e) {
      return fallback;
    }
  }
}
