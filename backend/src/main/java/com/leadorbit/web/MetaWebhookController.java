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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

  private static final Logger log = LoggerFactory.getLogger(MetaWebhookController.class);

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
      log.warn(
          "Meta lead webhook rejected: invalid signature signaturePresent={} bodyBytes={}",
          signature != null && !signature.isBlank(),
          rawBody == null ? 0 : rawBody.length());
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid Meta signature");
    }
    JsonNode root;
    try {
      root = mapper.readTree(rawBody);
    } catch (Exception e) {
      log.warn("Meta lead webhook payload parse failed: {}", e.getClass().getSimpleName());
      throw e;
    }
    int entries = root.path("entry").isArray() ? root.path("entry").size() : 0;
    log.info(
        "Meta lead webhook received object={} entries={} bodyBytes={}",
        root.path("object").asText(""),
        entries,
        rawBody == null ? 0 : rawBody.length());
    int accepted = 0;
    int duplicate = 0;
    int skipped = 0;
    if (root.path("entry").isArray()) {
      for (JsonNode entry : root.path("entry")) {
        String pageId = entry.path("id").asText("");
        if (!entry.path("changes").isArray()) {
          skipped++;
          log.warn("Meta lead webhook entry missing changes pageId={}", pageId);
          continue;
        }
        for (JsonNode change : entry.path("changes")) {
          String field = change.path("field").asText("");
          if (!"leadgen".equals(field)) {
            skipped++;
            log.info("Meta lead webhook skipped non-leadgen field={} pageId={}", field, pageId);
            continue;
          }
          JsonNode value = change.path("value");
          String leadgenId = value.path("leadgen_id").asText("");
          String formId = value.path("form_id").asText("");
          if (pageId.isBlank()) {
            pageId = value.path("page_id").asText("");
          }
          log.info(
              "Meta lead webhook leadgen pageId={} formId={} leadgenId={}",
              pageId,
              formId,
              leadgenId);
          if (leadgenId.isBlank()) {
            skipped++;
            log.warn("Meta lead webhook skipped blank leadgen id pageId={} formId={}", pageId, formId);
            continue;
          }
          // Enrich payload with page id for durable processing
          Map<String, Object> payload = mapper.convertValue(value, Map.class);
          payload.put("page_id", pageId);
          String payloadJson = mapper.writeValueAsString(payload);
          var acceptedEvent = events.acceptDelivery(leadgenId, pageId, formId, payloadJson);
          if (acceptedEvent.isEmpty()) {
            duplicate++;
            log.info(
                "Meta lead webhook duplicate or in-flight pageId={} leadgenId={}", pageId, leadgenId);
            continue;
          }
          accepted++;
          // Best-effort immediate process; durable worker recovers failures
          try {
            ingest.processLeadgenId(leadgenId);
          } catch (Exception e) {
            log.warn(
                "Meta lead webhook immediate process failed pageId={} leadgenId={} err={}",
                pageId,
                leadgenId,
                e.getClass().getSimpleName());
          }
        }
      }
    } else {
      log.warn("Meta lead webhook payload has no entry array");
    }
    log.info(
        "Meta lead webhook handled accepted={} duplicateOrInFlight={} skipped={}",
        accepted,
        duplicate,
        skipped);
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
