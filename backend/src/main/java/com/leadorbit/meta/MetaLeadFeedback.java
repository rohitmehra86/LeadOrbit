package com.leadorbit.meta;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.MetaConnectionStore;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Tells Meta what happened to an Instant Form lead after it arrived (contacted, site visit, won
 * ...), through the Conversions API for CRM. Meta uses these to find more people like the ones
 * who actually visit and buy, instead of people who only fill forms. Runs in the background and
 * never blocks or fails the CRM update; the result is written to the lead's timeline.
 */
@Service
public class MetaLeadFeedback {

  private static final Logger log = LoggerFactory.getLogger(MetaLeadFeedback.class);

  public static final String ACTIVITY = "meta_feedback";

  /** CRM stage → event name Meta shows in Events Manager. "new" is the lead itself. */
  static final Map<String, String> EVENTS =
      Map.of(
          "contacted", "Contacted",
          "qualified", "Qualified",
          "site_visit", "Site visit",
          "negotiation", "Negotiation",
          "won", "Won",
          "lost", "Lost");

  private final LeadStore leads;
  private final MetaConnectionStore connections;
  private final MetaGraphClient graph;
  private final ObjectMapper mapper;
  private final ExecutorService worker =
      Executors.newSingleThreadExecutor(
          r -> {
            Thread t = new Thread(r, "meta-lead-feedback");
            t.setDaemon(true);
            return t;
          });

  public MetaLeadFeedback(
      LeadStore leads, MetaConnectionStore connections, MetaGraphClient graph, ObjectMapper mapper) {
    this.leads = leads;
    this.connections = connections;
    this.graph = graph;
    this.mapper = mapper;
  }

  /** Called after a lead's stage changed. Returns at once; the send happens in the background. */
  public void stageChanged(String orgId, LeadStore.Lead lead, String stage) {
    if (lead == null || !EVENTS.containsKey(stage)) return;
    worker.submit(() -> send(orgId, lead, stage));
  }

  /** Sends one stage event now. Package-private so tests can run it without the background thread. */
  void send(String orgId, LeadStore.Lead lead, String stage) {
    try {
      Optional<String> leadgenId = leads.findMetaLeadgenId(orgId, lead.id());
      if (leadgenId.isEmpty()) return; // Website or manual lead: Meta has nothing to match it to.
      MetaConnectionStore.Connection conn = connections.findSecrets(orgId).orElse(null);
      if (conn == null || MetaDemoSupport.isDemoToken(conn.accessToken())) return;
      String dataset = datasetFor(conn);
      if (dataset == null) {
        note(
            orgId,
            lead,
            "Meta wasn't told about \""
                + EVENTS.get(stage)
                + "\": no Meta Pixel / dataset is linked. Choose one in Integrations → Meta.");
        return;
      }
      String data = mapper.writeValueAsString(List.of(event(lead, leadgenId.get(), stage, Instant.now())));
      graph.sendDatasetEvents(dataset, conn.accessToken(), data);
      note(orgId, lead, "Meta was told this lead reached \"" + EVENTS.get(stage) + "\".");
    } catch (Exception e) {
      log.warn("Meta lead feedback failed for org {} lead {}: {}", orgId, lead.id(), e.getMessage());
      note(orgId, lead, "Couldn't tell Meta about \"" + EVENTS.get(stage) + "\": " + e.getMessage());
    }
  }

  private String datasetFor(MetaConnectionStore.Connection conn) {
    if (conn.pixelId() != null && !conn.pixelId().isBlank()) return conn.pixelId();
    if (conn.adAccountId() == null || conn.adAccountId().isBlank()) return null;
    try {
      var pixels = graph.listPixels(conn.accessToken(), conn.adAccountId());
      return pixels.isEmpty() ? null : pixels.get(0).id();
    } catch (Exception e) {
      return null;
    }
  }

  private void note(String orgId, LeadStore.Lead lead, String body) {
    try {
      leads.addActivity(orgId, lead.id(), null, ACTIVITY, body);
    } catch (Exception e) {
      log.debug("Could not save Meta feedback note: {}", e.getMessage());
    }
  }

  /** One Conversions API for CRM event, matched by the Meta lead id (plus hashed phone/email). */
  static Map<String, Object> event(LeadStore.Lead lead, String leadgenId, String stage, Instant at) {
    Map<String, Object> user = new LinkedHashMap<>();
    user.put("lead_id", leadgenId);
    String phone = normalPhone(lead.phone());
    if (phone != null) user.put("ph", List.of(sha256(phone)));
    String email = lead.email() == null ? "" : lead.email().trim().toLowerCase(Locale.ROOT);
    if (!email.isEmpty()) user.put("em", List.of(sha256(email)));

    Map<String, Object> e = new LinkedHashMap<>();
    e.put("event_name", EVENTS.get(stage));
    e.put("event_time", at.getEpochSecond());
    e.put("event_id", lead.id() + ":" + stage);
    e.put("action_source", "system_generated");
    e.put("user_data", user);
    e.put("custom_data", Map.of("event_source", "crm", "lead_event_source", "LeadOrbit"));
    return e;
  }

  /** Digits only, with India's 91 added to a plain 10-digit mobile number. */
  static String normalPhone(String raw) {
    if (raw == null) return null;
    String digits = raw.replaceAll("\\D", "");
    if (digits.startsWith("0") && digits.length() == 11) digits = digits.substring(1);
    if (digits.length() == 10) digits = "91" + digits;
    return digits.length() >= 11 ? digits : null;
  }

  static String sha256(String value) {
    try {
      byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(hash);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
