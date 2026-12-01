package com.leadorbit.billing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class PaymentProviders {

  public record CheckoutSession(
      boolean ok,
      String provider,
      String checkoutUrl,
      String providerSessionId,
      String error) {}

  private final ObjectMapper mapper;
  private final String razorpayKeyId;
  private final String razorpayKeySecret;
  private final String razorpayWebhookSecret;
  private final String stripeSecretKey;
  private final String stripeWebhookSecret;
  private final String frontendUrl;

  public PaymentProviders(
      ObjectMapper mapper,
      @Value("${leadorbit.billing.razorpay.key-id:}") String razorpayKeyId,
      @Value("${leadorbit.billing.razorpay.key-secret:}") String razorpayKeySecret,
      @Value("${leadorbit.billing.razorpay.webhook-secret:}") String razorpayWebhookSecret,
      @Value("${leadorbit.billing.stripe.secret-key:}") String stripeSecretKey,
      @Value("${leadorbit.billing.stripe.webhook-secret:}") String stripeWebhookSecret,
      @Value("${leadorbit.frontend-url:http://127.0.0.1:34127}") String frontendUrl) {
    this.mapper = mapper;
    this.razorpayKeyId = nz(razorpayKeyId);
    this.razorpayKeySecret = nz(razorpayKeySecret);
    this.razorpayWebhookSecret = nz(razorpayWebhookSecret);
    this.stripeSecretKey = nz(stripeSecretKey);
    this.stripeWebhookSecret = nz(stripeWebhookSecret);
    this.frontendUrl =
        frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
  }

  public boolean razorpayConfigured() {
    return !razorpayKeyId.isBlank() && !razorpayKeySecret.isBlank();
  }

  public boolean stripeConfigured() {
    return !stripeSecretKey.isBlank();
  }

  public CheckoutSession createCheckout(
      String provider,
      String orgId,
      String planCode,
      String cycle,
      int amountPaise,
      String currency)
      throws Exception {
    if ("stripe".equalsIgnoreCase(provider)) {
      return createStripeCheckout(orgId, planCode, cycle, amountPaise, currency);
    }
    return createRazorpayOrder(orgId, planCode, cycle, amountPaise, currency);
  }

  private CheckoutSession createRazorpayOrder(
      String orgId, String planCode, String cycle, int amountPaise, String currency)
      throws Exception {
    if (!razorpayConfigured()) {
      return new CheckoutSession(
          false, "razorpay", null, null, "RAZORPAY_KEY_ID/SECRET not configured");
    }
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("amount", amountPaise);
    body.put("currency", currency == null || currency.isBlank() ? "INR" : currency);
    body.put("receipt", "lo-" + orgId.substring(0, Math.min(8, orgId.length())) + "-" + System.currentTimeMillis());
    body.put(
        "notes",
        Map.of("orgId", orgId, "planCode", planCode, "billingCycle", cycle == null ? "monthly" : cycle));
    String auth =
        Base64.getEncoder()
            .encodeToString((razorpayKeyId + ":" + razorpayKeySecret).getBytes(StandardCharsets.UTF_8));
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(URI.create("https://api.razorpay.com/v1/orders"))
            .timeout(Duration.ofSeconds(30))
            .header("Authorization", "Basic " + auth)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
            .build();
    HttpResponse<String> response =
        HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() >= 300) {
      return new CheckoutSession(
          false, "razorpay", null, null, "razorpay_http_" + response.statusCode());
    }
    JsonNode root = mapper.readTree(response.body());
    String orderId = root.path("id").asText();
    // Hosted checkout URL is opened via Razorpay Checkout.js; expose order id for client.
    String url =
        frontendUrl
            + "/app/"
            + orgId
            + "/billing?razorpay_order_id="
            + orderId
            + "&plan="
            + planCode;
    return new CheckoutSession(true, "razorpay", url, orderId, null);
  }

  private CheckoutSession createStripeCheckout(
      String orgId, String planCode, String cycle, int amountPaise, String currency)
      throws Exception {
    if (!stripeConfigured()) {
      return new CheckoutSession(false, "stripe", null, null, "STRIPE_SECRET_KEY not configured");
    }
    // Stripe expects amount in smallest currency unit; paise for INR, cents for USD.
    String success = frontendUrl + "/app/" + orgId + "/billing?paid=1";
    String cancel = frontendUrl + "/app/" + orgId + "/billing?canceled=1";
    String form =
        "mode=payment"
            + "&success_url="
            + enc(success)
            + "&cancel_url="
            + enc(cancel)
            + "&line_items[0][price_data][currency]="
            + enc(currency == null || currency.isBlank() ? "inr" : currency.toLowerCase())
            + "&line_items[0][price_data][product_data][name]="
            + enc("LeadOrbit " + planCode)
            + "&line_items[0][price_data][unit_amount]="
            + amountPaise
            + "&line_items[0][quantity]=1"
            + "&metadata[orgId]="
            + enc(orgId)
            + "&metadata[planCode]="
            + enc(planCode)
            + "&metadata[billingCycle]="
            + enc(cycle == null ? "monthly" : cycle);
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(URI.create("https://api.stripe.com/v1/checkout/sessions"))
            .timeout(Duration.ofSeconds(30))
            .header("Authorization", "Bearer " + stripeSecretKey)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form))
            .build();
    HttpResponse<String> response =
        HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() >= 300) {
      return new CheckoutSession(
          false, "stripe", null, null, "stripe_http_" + response.statusCode());
    }
    JsonNode root = mapper.readTree(response.body());
    return new CheckoutSession(
        true, "stripe", root.path("url").asText(null), root.path("id").asText(null), null);
  }

  public boolean verifyRazorpaySignature(String body, String signatureHeader) {
    if (razorpayWebhookSecret.isBlank() || signatureHeader == null || signatureHeader.isBlank()) {
      return false;
    }
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(
          new SecretKeySpec(
              razorpayWebhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      String expected = HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
      return constantTimeEquals(expected, signatureHeader.trim());
    } catch (Exception e) {
      return false;
    }
  }

  /**
   * Stripe webhook signature verification (v1). Returns false if secret missing or signature invalid.
   */
  public boolean verifyStripeSignature(String body, String stripeSignatureHeader) {
    if (stripeWebhookSecret.isBlank()
        || stripeSignatureHeader == null
        || stripeSignatureHeader.isBlank()) {
      return false;
    }
    try {
      String timestamp = null;
      String v1 = null;
      for (String part : stripeSignatureHeader.split(",")) {
        String[] kv = part.split("=", 2);
        if (kv.length != 2) continue;
        if ("t".equals(kv[0].trim())) timestamp = kv[1].trim();
        if ("v1".equals(kv[0].trim())) v1 = kv[1].trim();
      }
      if (timestamp == null || v1 == null) return false;
      String signed = timestamp + "." + body;
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(
          new SecretKeySpec(
              stripeWebhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      String expected = HexFormat.of().formatHex(mac.doFinal(signed.getBytes(StandardCharsets.UTF_8)));
      return constantTimeEquals(expected, v1);
    } catch (Exception e) {
      return false;
    }
  }

  private static boolean constantTimeEquals(String a, String b) {
    if (a == null || b == null || a.length() != b.length()) return false;
    int r = 0;
    for (int i = 0; i < a.length(); i++) {
      r |= a.charAt(i) ^ b.charAt(i);
    }
    return r == 0;
  }

  private static String nz(String s) {
    return s == null ? "" : s.trim();
  }

  private static String enc(String s) {
    return java.net.URLEncoder.encode(s, StandardCharsets.UTF_8);
  }
}
