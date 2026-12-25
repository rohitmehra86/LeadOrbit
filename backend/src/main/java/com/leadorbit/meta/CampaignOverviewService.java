package com.leadorbit.meta;

import com.fasterxml.jackson.databind.JsonNode;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.MetaConnectionStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Live summary of every published campaign for the Campaigns list: plain-language phase, Meta
 * review, thumbnail, placements, schedule, spend and leads. One batched Graph read per page.
 */
@Service
public class CampaignOverviewService {

  /** Phases shown to users. Order matters only for documentation. */
  public static final String NOT_LIVE = "not_live";
  public static final String IN_REVIEW = "in_review";
  public static final String LIVE = "live";
  public static final String PAUSED = "paused";
  public static final String REJECTED = "rejected";
  public static final String ENDED = "ended";

  static final String INSIGHT_FIELDS =
      "spend,impressions,reach,inline_link_clicks,cost_per_inline_link_click,actions,cost_per_action_type";

  static final String AD_FIELDS =
      "effective_status,ad_review_feedback,"
          + "creative{image_url,thumbnail_url},"
          + "adset{start_time,end_time,daily_budget,lifetime_budget,optimization_goal,destination_type,targeting},"
          + "campaign{name,status,effective_status,insights.date_preset(maximum){"
          + INSIGHT_FIELDS
          + "}},"
          + "insights.date_preset(maximum){"
          + INSIGHT_FIELDS
          + "}";

  /** Meta action types counted as leads (Instant forms and the lead page Pixel). */
  static final List<String> LEAD_ACTIONS =
      List.of("lead", "onsite_conversion.lead_grouped", "leadgen_grouped", "offsite_conversion.fb_pixel_lead");

  /** Meta action types counted as WhatsApp / Messenger conversations started. */
  static final List<String> CHAT_ACTIONS =
      List.of(
          "onsite_conversion.messaging_conversation_started_7d",
          "onsite_conversion.total_messaging_connection");

  private static final Set<String> REVIEWING = Set.of("PENDING_REVIEW", "IN_PROCESS", "PREAPPROVED");
  private static final Set<String> REJECTED_STATES = Set.of("DISAPPROVED", "WITH_ISSUES");

  private final LeadStore leads;
  private final MetaConnectionStore connections;
  private final MetaGraphClient graph;

  public CampaignOverviewService(
      LeadStore leads, MetaConnectionStore connections, MetaGraphClient graph) {
    this.leads = leads;
    this.connections = connections;
    this.graph = graph;
  }

  /**
   * Turns Meta's statuses into one phase a user understands.
   *
   * @param campaignStatus the campaign's own on/off switch (ACTIVE / PAUSED)
   * @param adEffective the ad's effective_status (includes review state)
   * @param end the ad set end time, or null
   * @param spend lifetime spend so far
   */
  static String phase(String campaignStatus, String adEffective, Instant end, double spend, Instant now) {
    String ad = adEffective == null ? "" : adEffective.toUpperCase(Locale.ROOT);
    if (REJECTED_STATES.contains(ad)) return REJECTED;
    if (end != null && end.isBefore(now)) return ENDED;
    boolean on = "ACTIVE".equalsIgnoreCase(campaignStatus);
    if (!on) return spend > 0 ? PAUSED : NOT_LIVE;
    if (REVIEWING.contains(ad)) return IN_REVIEW;
    if (ad.contains("PAUSED")) return PAUSED;
    return LIVE;
  }

  /** Meta's review result on its own, independent of whether the campaign is switched on. */
  static String review(String adEffective) {
    String ad = adEffective == null ? "" : adEffective.toUpperCase(Locale.ROOT);
    if (REJECTED_STATES.contains(ad)) return "rejected";
    if (REVIEWING.contains(ad)) return "pending";
    if (ad.isEmpty()) return null;
    if (ad.contains("PAUSED")) return null; // paused hides the review state
    return "approved";
  }

  /** Summary of one ad as read from Graph (fields = {@link #AD_FIELDS}). */
  static Map<String, Object> summarize(JsonNode ad, Instant now) {
    Map<String, Object> s = new LinkedHashMap<>();
    String adEffective = textOrNull(ad.path("effective_status"));
    JsonNode adset = ad.path("adset");
    JsonNode targeting = adset.path("targeting");
    JsonNode insight = insightRow(ad);
    Double reportedSpend = decimalField(insight, "spend");
    double spend = reportedSpend == null ? 0 : reportedSpend;
    String endRaw = textOrNull(adset.path("end_time"));
    Instant end = null;
    try {
      end = endRaw == null ? null : MetaCampaignEditService.parseInstant(endRaw);
    } catch (IllegalArgumentException ignored) {
      // unreadable end time — treat as open-ended
    }
    String campaignStatus = textOrNull(ad.path("campaign").path("status"));

    s.put("phase", phase(campaignStatus, adEffective, end, spend, now));
    s.put("review", review(adEffective));
    s.put("reviewMessages", MetaCampaignEditService.reviewMessages(ad.path("ad_review_feedback")));
    s.put("campaignStatus", campaignStatus);
    s.put("adStatus", adEffective);
    String image = textOrNull(ad.path("creative").path("image_url"));
    s.put("thumbnailUrl", image != null ? image : textOrNull(ad.path("creative").path("thumbnail_url")));
    s.put("placements", platforms(targeting));
    s.put("reelsOnly", MetaCampaignEditService.reelsOnly(targeting));
    s.put("startTime", iso(textOrNull(adset.path("start_time"))));
    s.put("endTime", iso(endRaw));
    long lifetime = adset.path("lifetime_budget").asLong(0);
    s.put("budgetType", lifetime > 0 ? "lifetime" : "daily");
    long minor = lifetime > 0 ? lifetime : adset.path("daily_budget").asLong(0);
    s.put("budgetAmount", minor > 0 ? minor / 100.0 : null);
    List<Double> radii = new ArrayList<>();
    for (JsonNode l : targeting.path("geo_locations").path("custom_locations")) {
      double r = l.path("radius").asDouble();
      if ("mile".equalsIgnoreCase(l.path("distance_unit").asText())) r = r * 1.609344;
      radii.add(Math.round(r * 10) / 10.0);
    }
    s.put("areaCount", radii.size());
    s.put("radiusKm", radii.isEmpty() ? null : radii.get(0));
    s.put("spend", reportedSpend);
    s.put("impressions", insight.isMissingNode() ? null : insight.path("impressions").asLong(0));
    s.put("reach", insight.isMissingNode() ? null : insight.path("reach").asLong(0));
    putListingMetrics(s, adset, insight);
    return s;
  }

  /**
   * Campaign insights when Meta returned them, otherwise the ad's own insights. A missing row means
   * Meta has not reported delivery yet.
   */
  static JsonNode insightRow(JsonNode ad) {
    JsonNode campaignInsight = ad.path("campaign").path("insights").path("data").path(0);
    if (!campaignInsight.isMissingNode()) return campaignInsight;
    return ad.path("insights").path("data").path(0);
  }

  /**
   * Ads Manager listing numbers. A field Meta did not return stays null so the list can show an
   * empty value instead of a made-up zero.
   */
  static void putListingMetrics(Map<String, Object> s, JsonNode adset, JsonNode insight) {
    Long linkClicks = longField(insight, "inline_link_clicks");
    s.put("linkClicks", linkClicks);
    Double cpc = decimalField(insight, "cost_per_inline_link_click");
    if (cpc == null && linkClicks != null && linkClicks > 0) {
      Double spend = decimalField(insight, "spend");
      if (spend != null) cpc = Math.round((spend / linkClicks) * 100.0) / 100.0;
    }
    s.put("costPerLinkClick", cpc);

    String goal = textOrNull(adset.path("optimization_goal"));
    String destination = textOrNull(adset.path("destination_type"));
    List<String> resultActions = resultActions(goal, destination);
    s.put("resultLabel", resultLabel(goal, destination));
    Long results = insight.isMissingNode() ? null : actionCount(insight.path("actions"), resultActions);
    s.put("results", results);
    Double costPerResult = insight.isMissingNode() ? null : actionCost(insight.path("cost_per_action_type"), resultActions);
    if (costPerResult == null && results != null && results > 0) {
      Double spend = decimalField(insight, "spend");
      if (spend != null) costPerResult = Math.round((spend / results) * 100.0) / 100.0;
    }
    s.put("costPerResult", costPerResult);
  }

  static List<String> resultActions(String goal, String destination) {
    String g = goal == null ? "" : goal.toUpperCase(Locale.ROOT);
    String d = destination == null ? "" : destination.toUpperCase(Locale.ROOT);
    if ("CONVERSATIONS".equals(g) || "WHATSAPP".equals(d) || "MESSENGER".equals(d)) return CHAT_ACTIONS;
    return LEAD_ACTIONS;
  }

  static String resultLabel(String goal, String destination) {
    String g = goal == null ? "" : goal.toUpperCase(Locale.ROOT);
    String d = destination == null ? "" : destination.toUpperCase(Locale.ROOT);
    if ("CONVERSATIONS".equals(g) || "WHATSAPP".equals(d) || "MESSENGER".equals(d)) {
      return "Messaging conversations";
    }
    return "Leads";
  }

  /** Largest matching action value, or null when Meta did not return an actions list. */
  static Long actionCount(JsonNode actions, List<String> types) {
    if (actions == null || !actions.isArray()) return null;
    long best = 0;
    for (JsonNode a : actions) {
      if (types.contains(a.path("action_type").asText(""))) {
        best = Math.max(best, Math.round(a.path("value").asDouble(0)));
      }
    }
    return best;
  }

  static Double actionCost(JsonNode costs, List<String> types) {
    if (costs == null || !costs.isArray()) return null;
    Double best = null;
    for (JsonNode a : costs) {
      if (!types.contains(a.path("action_type").asText(""))) continue;
      double value = a.path("value").asDouble(Double.NaN);
      if (Double.isNaN(value)) continue;
      best = best == null ? value : Math.min(best, value);
    }
    return best;
  }

  static Long longField(JsonNode row, String field) {
    if (row == null || row.isMissingNode() || !row.has(field) || row.path(field).isNull()) return null;
    return row.path(field).asLong();
  }

  static Double decimalField(JsonNode row, String field) {
    if (row == null || row.isMissingNode() || !row.has(field) || row.path(field).isNull()) return null;
    double value = row.path(field).asDouble(Double.NaN);
    return Double.isNaN(value) ? null : value;
  }

  /** Publisher platforms in lowercase; empty list means Meta's automatic placements. */
  static List<String> platforms(JsonNode targeting) {
    List<String> out = new ArrayList<>();
    for (JsonNode p : targeting.path("publisher_platforms")) {
      out.add(p.asText().toLowerCase(Locale.ROOT));
    }
    return out;
  }

  /** Summaries keyed by Meta campaign id, plus whether Meta could be read. */
  public Map<String, Object> overview(String orgId) {
    List<LeadStore.LaunchPlan> plans = leads.listLaunchPlans(orgId);
    Map<String, Integer> leadCounts = leads.countLeadsByCampaign(orgId);
    Map<String, Map<String, Object>> items = new LinkedHashMap<>();
    Map<String, String> adToCampaign = new LinkedHashMap<>();
    Map<String, String> savedNames = new LinkedHashMap<>();
    for (LeadStore.LaunchPlan p : plans) {
      if (p.metaCampaignId() != null) savedNames.put(p.metaCampaignId(), p.name());
      if (p.metaCampaignId() == null || p.metaCampaignId().isBlank()) continue;
      Map<String, Object> s = new LinkedHashMap<>();
      // Local fallback until (or unless) Meta answers.
      s.put("phase", "active".equalsIgnoreCase(p.status()) ? LIVE : NOT_LIVE);
      s.put("live", false);
      s.put("leads", leadCounts.getOrDefault(p.metaCampaignId(), 0));
      items.put(p.metaCampaignId(), s);
      if (!p.metaCampaignId().startsWith("demo_") && p.metaAdId() != null && !p.metaAdId().isBlank()) {
        adToCampaign.put(p.metaAdId(), p.metaCampaignId());
      }
    }

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("items", items);
    MetaConnectionStore.Connection conn;
    try {
      conn = connections.findSecrets(orgId).orElse(null);
    } catch (Exception e) {
      conn = null;
    }
    if (conn == null || MetaDemoSupport.isDemoToken(conn.accessToken()) || adToCampaign.isEmpty()) {
      out.put("live", false);
      return out;
    }
    out.put("instagram", conn.igUsername() == null ? conn.igUserId() : conn.igUsername());
    out.put("adAccountId", conn.adAccountId());

    Instant now = Instant.now();
    java.util.Set<String> goneAds = new java.util.LinkedHashSet<>();
    Map<String, JsonNode> ads = readAds(new ArrayList<>(adToCampaign.keySet()), conn.accessToken(), goneAds);
    int read = 0;
    int removed = 0;
    for (var e : adToCampaign.entrySet()) {
      JsonNode ad = ads.get(e.getKey());
      if (ad == null) continue;
      String campaignId = e.getValue();
      read++;
      // Deleted or archived in Ads Manager: remove it here too.
      if (deletedOnMeta(ad.path("effective_status")) || deletedOnMeta(ad.path("campaign").path("effective_status"))) {
        markDeleted(orgId, campaignId, items);
        removed++;
        continue;
      }
      Map<String, Object> s = items.get(campaignId);
      s.putAll(summarize(ad, now));
      s.put("live", true);
      // Renamed in Ads Manager: keep LeadOrbit's name the same.
      String metaName = textOrNull(ad.path("campaign").path("name"));
      if (metaName != null && !metaName.equals(savedNames.get(campaignId))) {
        leads.updateLaunchPlanDetails(orgId, campaignId, metaName, null, null, null, null);
        s.put("name", metaName);
      }
    }
    // An ad Meta can't find while the rest of the account reads fine: check the campaign itself,
    // so deleting one ad in Ads Manager doesn't remove a campaign that still runs.
    if (read > 0) {
      for (String adId : goneAds) {
        String campaignId = adToCampaign.get(adId);
        if (campaignGone(campaignId, conn.accessToken())) {
          markDeleted(orgId, campaignId, items);
          removed++;
          read++;
        }
      }
    }
    if (removed > 0) out.put("removed", removed);
    out.put("live", read > 0);
    if (read < adToCampaign.size()) {
      out.put(
          "warning",
          read == 0
              ? "Couldn't reach Meta right now — showing what LeadOrbit saved. Try Refresh."
              : "Some campaigns couldn't be read from Meta (deleted in Ads Manager?).");
    }
    return out;
  }

  /** Meta's status for a deleted or archived object. */
  static boolean deletedOnMeta(JsonNode status) {
    String s = textOrNull(status);
    return s != null && (s.equalsIgnoreCase("DELETED") || s.equalsIgnoreCase("ARCHIVED"));
  }

  private void markDeleted(String orgId, String campaignId, Map<String, Map<String, Object>> items) {
    leads.updateLaunchPlanStatus(orgId, campaignId, MetaCampaignEditService.DELETED);
    items.remove(campaignId);
  }

  private boolean campaignGone(String campaignId, String token) {
    try {
      return deletedOnMeta(graph.getObject(campaignId, token, "effective_status").path("effective_status"));
    } catch (Exception e) {
      return MetaCampaignEditService.isGone(e.getMessage());
    }
  }

  /**
   * Batched read, falling back to one-by-one so a single deleted ad doesn't hide the rest. Ads
   * Meta says don't exist are added to {@code gone}.
   */
  private Map<String, JsonNode> readAds(List<String> adIds, String token, java.util.Set<String> gone) {
    Map<String, JsonNode> out = new LinkedHashMap<>();
    try {
      JsonNode root = graph.getMany(adIds, token, AD_FIELDS);
      for (String id : adIds) {
        if (root.has(id)) out.put(id, root.get(id));
      }
      return out;
    } catch (Exception batchFailed) {
      for (String id : adIds) {
        try {
          out.put(id, graph.getObject(id, token, AD_FIELDS));
        } catch (Exception e) {
          // skipped — reported via the warning, or checked as deleted
          if (MetaCampaignEditService.isGone(e.getMessage())) gone.add(id);
        }
      }
      return out;
    }
  }

  private static String iso(String metaTime) {
    if (metaTime == null) return null;
    try {
      return MetaCampaignEditService.parseInstant(metaTime).toString();
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private static String textOrNull(JsonNode n) {
    return n == null || n.isMissingNode() || n.isNull() || n.asText().isBlank() ? null : n.asText();
  }
}
