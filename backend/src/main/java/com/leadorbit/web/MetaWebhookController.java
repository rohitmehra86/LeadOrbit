package com.leadorbit.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.meta.MetaLeadgenIngestService;
import com.leadorbit.store.MetaWebhookEventStore;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class MetaWebhookController {

  private final ObjectMapper mapper;
  private final MetaWebhookEventStore events;
  private final MetaLeadgenIngestService ingest;
  private final String appSecret;
  private final String verifyToken;

  public MetaWebhookController(
      ObjectMapper mapper,
      MetaWebhookEventStore events,
      MetaLeadgenIngestService ingest,
      @Value("${leadorbit.meta.app-secret:}") String appSecret,
      @Value("${leadorbit.meta.webhook-verify-token:leadorbit-meta-verify}") String verifyToken) {
    this.mapper = mapper;
    this.events = events;
    this.ingest = ingest;
    this.appSecret = appSecret == null ? "" : appSecret.trim();
    this.verifyToken = verifyToken;
  }

  @GetMapping(value = "/api/v1/meta/webhooks/leads", produces = MediaType.TEXT_PLAIN_VALUE)
  public String verify(
      @RequestParam(name = "hub.mode", required = false) String mode,
      @RequestParam(name = "hub.verify_token", required = false) String token,
      @RequestParam(name = "hub.challenge", required = false) String challenge) {
    if ("subscribe".equals(mode) && verifyToken.equals(token)) {
      return challenge == null ? "" : challenge;
    }
    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Webhook verification failed");
  }

  @PostMapping("/api/v1/meta/webhooks/leads")
  public Map<String, Object> ingest(
      @RequestBody String rawBody,
      @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature)
      throws Exception {
    if (!verifySignature(rawBody, signature)) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid Meta signature");
    }
    JsonNode root = mapper.readTree(rawBody);
    int accepted = 0;
    int duplicate = 0;
    if (root.path("entry").isArray()) {
      for (JsonNode entry : root.path("entry")) {
        String pageId = entry.path("id").asText("");
        for (JsonNode change : entry.path("changes")) {
          if (!"leadgen".equals(change.path("field").asText())) {
            continue;
          }
          JsonNode value = change.path("value");
          String leadgenId = value.path("leadgen_id").asText("");
          String formId = value.path("form_id").asText("");
          if (leadgenId.isBlank()) {
            continue;
          }
          // Enrich payload with page id for durable processing
          Map<String, Object> payload = mapper.convertValue(value, Map.class);
          payload.put("page_id", pageId);
          String payloadJson = mapper.writeValueAsString(payload);
          var acceptedEvent = events.acceptDelivery(leadgenId, pageId, formId, payloadJson);
          if (acceptedEvent.isEmpty()) {
            duplicate++;
            continue;
          }
          accepted++;
          // Best-effort immediate process; durable worker recovers failures
          try {
            ingest.processLeadgenId(leadgenId);
          } catch (Exception ignored) {
          }
        }
      }
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("ok", true);
    out.put("accepted", accepted);
    out.put("duplicateOrInFlight", duplicate);
    return out;
  }

  private boolean verifySignature(String body, String header) {
    if (appSecret.isBlank() || header == null || !header.startsWith("sha256=")) {
      return false;
    }
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      String expected =
          "sha256=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
      return constantTimeEquals(expected, header.trim());
    } catch (Exception e) {
      return false;
    }
  }

  private static boolean constantTimeEquals(String a, String b) {
    if (a == null || b == null || a.length() != b.length()) return false;
    int r = 0;
    for (int i = 0; i < a.length(); i++) r |= a.charAt(i) ^ b.charAt(i);
    return r == 0;
  }
}
