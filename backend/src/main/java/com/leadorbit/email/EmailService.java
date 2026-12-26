package com.leadorbit.email;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Transactional email via Resend HTTP API when configured. Never pretends delivery succeeded.
 */
@Service
public class EmailService {

  private static final Logger log = LoggerFactory.getLogger(EmailService.class);

  public record SendResult(boolean sent, String provider, String providerId, String error) {}

  private final ObjectMapper mapper;
  private final String resendKey;
  private final String fromAddress;
  private final String frontendUrl;

  public EmailService(
      ObjectMapper mapper,
      @Value("${leadorbit.email.resend-api-key:}") String resendKey,
      @Value("${leadorbit.email.from:LeadOrbit <onboarding@resend.dev>}") String fromAddress,
      @Value("${leadorbit.frontend-url:http://127.0.0.1:34127}") String frontendUrl) {
    this.mapper = mapper;
    this.resendKey = resendKey == null ? "" : resendKey.trim();
    this.fromAddress = fromAddress;
    this.frontendUrl =
        frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
  }

  public boolean configured() {
    return !resendKey.isBlank();
  }

  public String frontendUrl() {
    return frontendUrl;
  }

  public SendResult send(String to, String subject, String html, String text) {
    if (!configured()) {
      return new SendResult(
          false,
          "none",
          null,
          "RESEND_API_KEY not configured — email not delivered");
    }
    try {
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("from", fromAddress);
      body.put("to", List.of(to));
      body.put("subject", subject);
      body.put("html", html);
      if (text != null && !text.isBlank()) {
        body.put("text", text);
      }
      HttpRequest request =
          HttpRequest.newBuilder()
              .uri(URI.create("https://api.resend.com/emails"))
              .timeout(Duration.ofSeconds(30))
              .header("Authorization", "Bearer " + resendKey)
              .header("Content-Type", "application/json")
              .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
              .build();
      HttpResponse<String> response =
          HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() >= 300) {
        log.warn("Resend delivery failed status={} body={}", response.statusCode(), response.body());
        return new SendResult(false, "resend", null, "provider_http_" + response.statusCode());
      }
      String id = mapper.readTree(response.body()).path("id").asText(null);
      return new SendResult(true, "resend", id, null);
    } catch (Exception e) {
      log.warn("Resend delivery exception: {}", e.toString());
      return new SendResult(false, "resend", null, e.getClass().getSimpleName());
    }
  }

  public SendResult sendVerifyEmail(String to, String verifyUrl) {
    return send(
        to,
        "Verify your LeadOrbit email",
        "<p>Welcome to LeadOrbit.</p><p><a href=\""
            + verifyUrl
            + "\">Verify your email</a></p><p>If you did not create an account, ignore this message.</p>",
        "Verify your email: " + verifyUrl);
  }

  public SendResult sendPasswordReset(String to, String resetUrl) {
    return send(
        to,
        "Reset your LeadOrbit password",
        "<p>We received a password reset request.</p><p><a href=\""
            + resetUrl
            + "\">Reset password</a></p><p>This link expires in one hour.</p>",
        "Reset password: " + resetUrl);
  }

  public SendResult sendInvite(String to, String orgName, String role, String acceptUrl) {
    String safeOrg = escapeHtml(orgName);
    String safeRole = escapeHtml(role);
    return send(
        to,
        "You're invited to " + orgName + " on LeadOrbit",
        "<p>You have been invited to join <strong>"
            + safeOrg
            + "</strong> as <strong>"
            + safeRole
            + "</strong>.</p><p><a href=\""
            + escapeHtml(acceptUrl)
            + "\">Accept invitation</a></p><p>This invitation link expires in 7 days.</p>",
        "Accept invitation to " + orgName + ": " + acceptUrl + " (expires in 7 days).");
  }

  private static String escapeHtml(String value) {
    if (value == null) return "";
    return value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;");
  }
}
