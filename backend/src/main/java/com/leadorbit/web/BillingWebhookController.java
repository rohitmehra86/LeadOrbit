package com.leadorbit.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.billing.PaymentProviders;
import com.leadorbit.store.BillingStore;
import com.leadorbit.store.UserStore;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class BillingWebhookController {

  private final PaymentProviders payments;
  private final BillingStore billing;
  private final UserStore users;
  private final ObjectMapper mapper;
  private final JdbcTemplate jdbc;

  public BillingWebhookController(
      PaymentProviders payments,
      BillingStore billing,
      UserStore users,
      ObjectMapper mapper,
      JdbcTemplate jdbc) {
    this.payments = payments;
    this.billing = billing;
    this.users = users;
    this.mapper = mapper;
    this.jdbc = jdbc;
  }

  @PostMapping("/api/v1/billing/webhooks/razorpay")
  public Map<String, Object> razorpay(
      @RequestBody String rawBody,
      @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature)
      throws Exception {
    if (!payments.verifyRazorpaySignature(rawBody, signature)) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid Razorpay signature");
    }
    if (!recordEvent("razorpay", rawBody)) {
      return Map.of("ok", true, "duplicate", true);
    }
    JsonNode root = mapper.readTree(rawBody);
    String event = root.path("event").asText("");
    JsonNode payload = root.path("payload");
    if (event.contains("payment") && event.contains("captured")
        || "order.paid".equals(event)
        || event.endsWith(".paid")) {
      JsonNode entity =
          payload.has("payment")
              ? payload.path("payment").path("entity")
              : payload.path("order").path("entity");
      String orgId = entity.path("notes").path("orgId").asText("");
      String planCode = entity.path("notes").path("planCode").asText("growth");
      String cycle = entity.path("notes").path("billingCycle").asText("monthly");
      String providerSub = entity.path("id").asText("");
      if (!orgId.isBlank()) {
        billing.activatePaid(orgId, planCode, cycle, "razorpay", providerSub);
        users.audit(orgId, null, "billing.activated", "razorpay:" + providerSub);
      }
    } else if (event.contains("failed") || event.contains("canceled")) {
      JsonNode entity = payload.path("payment").path("entity");
      String orgId = entity.path("notes").path("orgId").asText("");
      if (!orgId.isBlank()) {
        billing.markPastDue(orgId);
        users.audit(orgId, null, "billing.failed", event);
      }
    }
    return Map.of("ok", true);
  }

  @PostMapping("/api/v1/billing/webhooks/stripe")
  public Map<String, Object> stripe(
      @RequestBody String rawBody,
      @RequestHeader(value = "Stripe-Signature", required = false) String signature)
      throws Exception {
    if (!payments.verifyStripeSignature(rawBody, signature)) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid Stripe signature");
    }
    if (!recordEvent("stripe", rawBody)) {
      return Map.of("ok", true, "duplicate", true);
    }
    JsonNode root = mapper.readTree(rawBody);
    String type = root.path("type").asText("");
    JsonNode obj = root.path("data").path("object");
    if ("checkout.session.completed".equals(type)) {
      String orgId = obj.path("metadata").path("orgId").asText("");
      String planCode = obj.path("metadata").path("planCode").asText("growth");
      String cycle = obj.path("metadata").path("billingCycle").asText("monthly");
      String providerSub = obj.path("id").asText("");
      String paymentStatus = obj.path("payment_status").asText("");
      if (!orgId.isBlank() && "paid".equals(paymentStatus)) {
        billing.activatePaid(orgId, planCode, cycle, "stripe", providerSub);
        users.audit(orgId, null, "billing.activated", "stripe:" + providerSub);
      } else if (!orgId.isBlank()) {
        users.audit(orgId, null, "billing.checkout_incomplete", paymentStatus);
      }
    } else if ("invoice.paid".equals(type)) {
      String orgId = obj.path("metadata").path("orgId").asText("");
      String planCode = obj.path("metadata").path("planCode").asText("growth");
      String cycle = obj.path("metadata").path("billingCycle").asText("monthly");
      if (!orgId.isBlank()) {
        billing.activatePaid(orgId, planCode, cycle, "stripe", obj.path("id").asText(""));
        users.audit(orgId, null, "billing.activated", "stripe:invoice");
      }
    } else if ("invoice.payment_failed".equals(type)) {
      String orgId = obj.path("metadata").path("orgId").asText("");
      if (!orgId.isBlank()) {
        billing.markPastDue(orgId);
        users.audit(orgId, null, "billing.failed", type);
      }
    } else if ("customer.subscription.deleted".equals(type)) {
      String orgId = obj.path("metadata").path("orgId").asText("");
      if (!orgId.isBlank()) {
        billing.cancel(orgId);
        users.audit(orgId, null, "billing.canceled", "stripe");
      }
    }
    return Map.of("ok", true);
  }

  private boolean recordEvent(String provider, String rawBody) {
    try {
      String hash = Integer.toHexString(rawBody.hashCode()) + "-" + rawBody.length();
      jdbc.update(
          """
          INSERT INTO lo_billing_events (id, provider, event_hash, payload)
          VALUES (?, ?, ?, ?)
          """,
          UUID.randomUUID().toString(),
          provider,
          hash,
          rawBody.length() > 8000 ? rawBody.substring(0, 8000) : rawBody);
      return true;
    } catch (Exception e) {
      // unique violation = duplicate
      return false;
    }
  }
}
