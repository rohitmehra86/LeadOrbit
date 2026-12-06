package com.leadorbit.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.billing.QuotaService;
import com.leadorbit.meta.MetaGraphClient;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.MetaConnectionStore;
import com.leadorbit.store.NotificationStore;
import com.leadorbit.store.UserStore;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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
  private final MetaConnectionStore connections;
  private final MetaGraphClient graph;
  private final LeadStore leads;
  private final UserStore users;
  private final QuotaService quotas;
  private final NotificationStore notifications;
  private final JdbcTemplate jdbc;
  private final String appSecret;
  private final String verifyToken;

  public MetaWebhookController(
      ObjectMapper mapper,
      MetaConnectionStore connections,
      MetaGraphClient graph,
      LeadStore leads,
      UserStore users,
      QuotaService quotas,
      NotificationStore notifications,
      JdbcTemplate jdbc,
      @Value("${leadorbit.meta.app-secret:}") String appSecret,
      @Value("${leadorbit.meta.webhook-verify-token:leadorbit-meta-verify}") String verifyToken) {
    this.mapper = mapper;
    this.connections = connections;
    this.graph = graph;
    this.leads = leads;
    this.notifications = notifications;
    this.users = users;
    this.quotas = quotas;
    this.jdbc = jdbc;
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
    int ingested = 0;
    int skipped = 0;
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
            skipped++;
            continue;
          }
          if (!claimEvent(leadgenId)) {
            skipped++;
            continue;
          }
          String orgId = resolveOrgForPage(pageId, formId);
          if (orgId == null) {
            skipped++;
            continue;
          }
          try {
            quotas.assertCanAddLead(orgId);
          } catch (ResponseStatusException e) {
            skipped++;
            continue;
          }
          var secrets = connections.findSecrets(orgId);
          if (secrets.isEmpty()) {
            skipped++;
            continue;
          }
          JsonNode leadJson = graph.getLeadById(secrets.get().accessToken(), leadgenId);
          Map<String, String> fields = parseFieldData(leadJson.path("field_data"));
          var created =
              leads.createLead(
                  orgId,
                  leadJson.path("campaign_id").asText(null),
                  pageId,
                  fields.getOrDefault("full_name", fields.get("name")),
                  fields.get("email"),
                  fields.getOrDefault("phone_number", fields.get("phone")),
                  "meta_instant_form",
                  leadJson.toString());
          users.audit(orgId, null, "meta.leadgen.ingest", leadgenId);
          try {
            notifications.notifyOrg(
                orgId,
                "lead",
                "New Meta Instant Form lead",
                (created.fullName() == null ? "Lead" : created.fullName())
                    + " via Instant Form");
          } catch (Exception ignored) {
          }
          ingested++;
        }
      }
    }
    return Map.of("ok", true, "ingested", ingested, "skipped", skipped);
  }

  private String resolveOrgForPage(String pageId, String formId) {
    try {
      var rows =
          jdbc.query(
              """
              SELECT org_id FROM lo_meta_connections
              WHERE page_id = ? OR lead_gen_form_id = ?
              LIMIT 1
              """,
              (rs, i) -> rs.getString("org_id"),
              pageId,
              formId);
      return rows.isEmpty() ? null : rows.get(0);
    } catch (Exception e) {
      return null;
    }
  }

  private boolean claimEvent(String leadgenId) {
    try {
      jdbc.update(
          "INSERT INTO lo_meta_webhook_events (id, leadgen_id) VALUES (?, ?)",
          UUID.randomUUID().toString(),
          leadgenId);
      return true;
    } catch (Exception e) {
      return false;
    }
  }

  private Map<String, String> parseFieldData(JsonNode fieldData) {
    Map<String, String> out = new LinkedHashMap<>();
    if (fieldData != null && fieldData.isArray()) {
      for (JsonNode n : fieldData) {
        String name = n.path("name").asText("").toLowerCase();
        String values = "";
        if (n.path("values").isArray() && !n.path("values").isEmpty()) {
          values = n.path("values").get(0).asText("");
        }
        out.put(name, values);
      }
    }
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
