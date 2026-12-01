package com.leadorbit.web;

import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.AiUsageStore;
import com.leadorbit.store.BillingStore;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.UserStore;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class BillingApiController {

  private final OrgAccessService access;
  private final BillingStore billing;
  private final UserStore users;
  private final LeadStore leads;
  private final AiUsageStore aiUsage;
  private final JdbcTemplate jdbc;

  public BillingApiController(
      OrgAccessService access,
      BillingStore billing,
      UserStore users,
      LeadStore leads,
      AiUsageStore aiUsage,
      JdbcTemplate jdbc) {
    this.access = access;
    this.billing = billing;
    this.users = users;
    this.leads = leads;
    this.aiUsage = aiUsage;
    this.jdbc = jdbc;
  }

  @GetMapping("/api/v1/billing/plans")
  public Map<String, Object> plans() {
    return Map.of("items", billing.listPlans());
  }

  @GetMapping("/api/v1/orgs/{orgId}/billing")
  public Map<String, Object> billing(@PathVariable String orgId) {
    access.requireMembership(orgId);
    var sub = billing.ensureTrial(orgId);
    int members = users.listOrgMembers(orgId).size();
    int leadCount = leads.listLeads(orgId).size();
    int campaigns = 0;
    try {
      Integer c =
          jdbc.queryForObject(
              "SELECT COUNT(*) FROM lo_meta_launch_plans WHERE org_id = ?", Integer.class, orgId);
      campaigns = c == null ? 0 : c;
    } catch (Exception ignored) {
    }
    int aiMonth = aiUsage.countThisMonth(orgId);

    Map<String, Object> usage = new LinkedHashMap<>();
    usage.put("users", members);
    usage.put("leads", leadCount);
    usage.put("campaigns", campaigns);
    usage.put("aiGenerationsThisMonth", aiMonth);
    usage.put(
        "limits",
        Map.of(
            "maxUsers", sub.getOrDefault("maxUsers", 3),
            "maxLeadsMonth", sub.getOrDefault("maxLeadsMonth", 100),
            "maxCampaigns", sub.getOrDefault("maxCampaigns", 3),
            "maxAiGenerationsMonth", sub.getOrDefault("maxAiGenerationsMonth", 50)));

    return Map.of(
        "subscription",
        sub,
        "usage",
        usage,
        "plans",
        billing.listPlans(),
        "note",
        "Checkout creates pending_payment only — Razorpay/Stripe webhook required for activation");
  }

  @PostMapping("/api/v1/orgs/{orgId}/billing/checkout")
  public Map<String, Object> checkout(
      @PathVariable String orgId, @RequestBody Map<String, String> body) {
    String userId = access.requireRole(orgId, "owner", "admin");
    String planCode = body.getOrDefault("planCode", "growth");
    String cycle = body.getOrDefault("billingCycle", "monthly");
    var result = billing.beginCheckout(orgId, planCode, cycle);
    users.audit(orgId, userId, "billing.checkout_intent", planCode + "/" + cycle);
    return result;
  }
}
