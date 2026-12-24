package com.leadorbit.web;

import com.leadorbit.billing.PaymentProviders;
import com.leadorbit.billing.QuotaService;
import com.leadorbit.security.AuthorizationService;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.BillingStore;
import com.leadorbit.store.UserStore;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class BillingApiController {

  private final OrgAccessService access;
  private final AuthorizationService authz;
  private final BillingStore billing;
  private final UserStore users;
  private final QuotaService quotas;
  private final PaymentProviders payments;

  public BillingApiController(
      OrgAccessService access,
      AuthorizationService authz,
      BillingStore billing,
      UserStore users,
      QuotaService quotas,
      PaymentProviders payments) {
    this.access = access;
    this.authz = authz;
    this.billing = billing;
    this.users = users;
    this.quotas = quotas;
    this.payments = payments;
  }

  @GetMapping("/api/v1/billing/plans")
  public Map<String, Object> plans() {
    return Map.of(
        "items",
        billing.listPlans(),
        "providers",
        Map.of(
            "razorpayConfigured", payments.razorpayConfigured(),
            "stripeConfigured", payments.stripeConfigured()));
  }

  @GetMapping("/api/v1/orgs/{orgId}/billing")
  public Map<String, Object> billing(@PathVariable String orgId) {
    authz.requirePermission(orgId, "billing.view");
    Map<String, Object> snap = quotas.snapshot(orgId);
    @SuppressWarnings("unchecked")
    Map<String, Object> sub = (Map<String, Object>) snap.getOrDefault("subscription", Map.of());
    Map<String, Object> usage = new LinkedHashMap<>();
    usage.put("users", snap.get("users"));
    usage.put("leads", snap.get("leads"));
    usage.put("campaigns", snap.get("campaigns"));
    usage.put("aiGenerationsThisMonth", snap.get("aiGenerationsThisMonth"));
    usage.put(
        "limits",
        Map.of(
            "maxUsers", sub.getOrDefault("maxUsers", 3),
            "maxLeadsMonth", sub.getOrDefault("maxLeadsMonth", 100),
            "maxCampaigns", sub.getOrDefault("maxCampaigns", 3),
            "maxAiGenerationsMonth", sub.getOrDefault("maxAiGenerationsMonth", 50)));
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("subscription", sub);
    out.put("usage", usage);
    out.put("plans", billing.listPlans());
    out.put(
        "providers",
        Map.of(
            "razorpayConfigured", payments.razorpayConfigured(),
            "stripeConfigured", payments.stripeConfigured()));
    out.put(
        "note",
        "Subscriptions activate only after signed provider webhooks confirm payment");
    return out;
  }

  @PostMapping("/api/v1/orgs/{orgId}/billing/checkout")
  public Map<String, Object> checkout(
      @PathVariable String orgId, @RequestBody Map<String, String> body) throws Exception {
    String userId = authz.requirePermission(orgId, "billing.change_plan").userId();
    String planCode = body.getOrDefault("planCode", "growth");
    String cycle = body.getOrDefault("billingCycle", "monthly");
    String provider = body.getOrDefault("provider", payments.razorpayConfigured() ? "razorpay" : "stripe");
    int amount = billing.planAmountPaise(planCode, cycle);
    if (amount <= 0) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "Selected plan does not require checkout");
    }
    var session = payments.createCheckout(provider, orgId, planCode, cycle, amount, "INR");
    if (!session.ok()) {
      throw new ResponseStatusException(
          HttpStatus.SERVICE_UNAVAILABLE,
          session.error() == null ? "Payment provider unavailable" : session.error());
    }
    billing.markPending(orgId, planCode, cycle, session.provider(), session.providerSessionId());
    users.audit(orgId, userId, "billing.checkout_intent", session.provider() + ":" + planCode);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("status", "pending_payment");
    out.put("provider", session.provider());
    out.put("checkoutUrl", session.checkoutUrl());
    out.put("providerSessionId", session.providerSessionId());
    out.put("amountPaise", amount);
    out.put(
        "note",
        "Payment not confirmed. Subscription stays pending_payment until webhook verification.");
    return out;
  }

  @PostMapping("/api/v1/orgs/{orgId}/billing/cancel")
  public Map<String, Object> cancel(@PathVariable String orgId) {
    String userId = authz.requirePermission(orgId, "billing.manage").userId();
    billing.cancel(orgId);
    users.audit(orgId, userId, "billing.cancel", "user_requested");
    return Map.of("ok", true, "status", "canceled");
  }
}
