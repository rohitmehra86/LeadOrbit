package com.leadorbit.meta;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.billing.QuotaService;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.MetaConnectionStore;
import com.leadorbit.store.MetaWebhookEventStore;
import com.leadorbit.store.NotificationStore;
import com.leadorbit.store.UserStore;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MetaLeadgenIngestService {

  private static final Logger log = LoggerFactory.getLogger(MetaLeadgenIngestService.class);

  private final MetaWebhookEventStore events;
  private final MetaConnectionStore connections;
  private final MetaGraphClient graph;
  private final LeadStore leads;
  private final QuotaService quotas;
  private final NotificationStore notifications;
  private final UserStore users;
  private final ObjectMapper mapper;
  private final org.springframework.jdbc.core.JdbcTemplate jdbc;

  public MetaLeadgenIngestService(
      MetaWebhookEventStore events,
      MetaConnectionStore connections,
      MetaGraphClient graph,
      LeadStore leads,
      QuotaService quotas,
      NotificationStore notifications,
      UserStore users,
      ObjectMapper mapper,
      org.springframework.jdbc.core.JdbcTemplate jdbc) {
    this.events = events;
    this.connections = connections;
    this.graph = graph;
    this.leads = leads;
    this.quotas = quotas;
    this.notifications = notifications;
    this.users = users;
    this.mapper = mapper;
    this.jdbc = jdbc;
  }

  public void processLeadgenId(String leadgenId) {
    var opt = events.findByLeadgenId(leadgenId);
    if (opt.isEmpty()) {
      return;
    }
    if (!events.markProcessing(leadgenId)) {
      return;
    }
    var ev = events.findByLeadgenId(leadgenId).orElseThrow();
    try {
      String pageId = ev.pageId() == null ? "" : ev.pageId();
      String formId = ev.formId() == null ? "" : ev.formId();
      if ((pageId.isBlank() || formId.isBlank()) && ev.payloadJson() != null) {
        JsonNode value = mapper.readTree(ev.payloadJson());
        if (pageId.isBlank()) pageId = value.path("page_id").asText(pageId);
        if (formId.isBlank()) formId = value.path("form_id").asText(formId);
      }
      log.info(
          "Leadgen processing start leadgenId={} pageId={} formId={}", leadgenId, pageId, formId);
      String orgId = resolveOrgForPage(pageId, formId);
      if (orgId == null) {
        log.warn(
            "Leadgen processing stopped: no organization mapped leadgenId={} pageId={} formId={}",
            leadgenId,
            pageId,
            formId);
        throw new IllegalStateException("No organization mapped for Page/form");
      }
      var sub = connections.readLeadgenSubscription(orgId);
      if (!MetaLeadgenSubscriptionService.STATUS_SUBSCRIBED.equals(sub.status())
          && !connections.findSecrets(orgId).map(c -> MetaDemoSupport.isDemoToken(c.accessToken())).orElse(false)) {
        // Still attempt ingest if token present, but record warning in audit
        users.audit(orgId, null, "meta.leadgen.warn", "ingest while subscription status=" + sub.status());
        log.warn(
            "Leadgen ingest while subscription status={} leadgenId={} orgId={} pageId={}",
            sub.status(),
            leadgenId,
            orgId,
            pageId);
      }
      quotas.assertCanAddLead(orgId);
      var pageToken = connections.findPageAccessToken(orgId);
      String tokenSource = pageToken.isPresent() ? "page" : "user";
      String token =
          pageToken
              .or(() -> connections.findSecrets(orgId).map(MetaConnectionStore.Connection::accessToken))
              .orElseThrow(() -> new IllegalStateException("No Meta token for organization"));
      log.info(
          "Leadgen Graph fetch leadgenId={} orgId={} pageId={} tokenSource={}",
          leadgenId,
          orgId,
          pageId,
          tokenSource);
      JsonNode leadJson = graph.getLeadById(token, leadgenId);
      if (leadJson == null) {
        throw new IllegalStateException("Meta Graph returned empty lead payload");
      }
      if (leadJson.has("error")) {
        throw new IllegalStateException(
            MetaGraphClient.formatMetaError("lead/" + leadgenId, leadJson.path("error")));
      }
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
              leadJson.toString(),
              leadgenId);
      users.audit(orgId, null, "meta.leadgen.ingest", leadgenId);
      try {
        notifications.notifyOrg(
            orgId,
            "lead",
            "New Meta Instant Form lead",
            (created.fullName() == null ? "Lead" : created.fullName()) + " via Instant Form");
      } catch (Exception ignored) {
      }
      events.markSucceeded(leadgenId, orgId);
      log.info(
          "Leadgen ingest succeeded leadgenId={} orgId={} pageId={} leadId={}",
          leadgenId,
          orgId,
          pageId,
          created.id());
    } catch (ResponseStatusException e) {
      events.markRetryOrFailed(leadgenId, e.getReason() == null ? e.getMessage() : e.getReason());
      log.warn("Leadgen ingest quota/blocked leadgenId={} detail={}", leadgenId, e.getReason());
    } catch (Exception e) {
      events.markRetryOrFailed(leadgenId, safe(e));
      log.warn("Leadgen ingest failed leadgenId={} err={}", leadgenId, safe(e));
    }
  }

  private String resolveOrgForPage(String pageId, String formId) {
    try {
      var rows =
          jdbc.query(
              """
              SELECT org_id FROM lo_meta_connections
              WHERE page_id = ? OR lead_gen_form_id = ?
              ORDER BY CASE WHEN leadgen_sub_status = 'subscribed' THEN 0 ELSE 1 END,
                       updated_at DESC
              LIMIT 1
              """,
              (rs, i) -> rs.getString("org_id"),
              pageId,
              formId);
      if (rows.isEmpty()) {
        log.warn("Leadgen org lookup found no connection pageId={} formId={}", pageId, formId);
        return null;
      }
      return rows.get(0);
    } catch (Exception e) {
      log.warn(
          "Leadgen org lookup failed pageId={} formId={} err={}",
          pageId,
          formId,
          e.getClass().getSimpleName());
      return null;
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

  private static String safe(Throwable e) {
    String m = e.getMessage();
    if (m == null) return "ingest failed";
    if (m.toLowerCase().contains("access_token") || m.toLowerCase().contains("bearer")) {
      return "Meta Graph lead retrieval failed";
    }
    return m.length() > 500 ? m.substring(0, 500) : m;
  }
}
