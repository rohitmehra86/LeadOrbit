package com.leadorbit.analytics;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.meta.MetaGraphClient;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.MetaConnectionStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Marketing analytics. Only displays Meta metrics when Graph returns them; otherwise marks fields
 * unavailable — never fabricates spend/CTR/ROI.
 */
@Service
public class MarketingAnalyticsService {

  private final JdbcTemplate jdbc;
  private final LeadStore leads;
  private final MetaConnectionStore connections;
  private final MetaGraphClient graph;
  private final ObjectMapper mapper;

  public MarketingAnalyticsService(
      JdbcTemplate jdbc,
      LeadStore leads,
      MetaConnectionStore connections,
      MetaGraphClient graph,
      ObjectMapper mapper) {
    this.jdbc = jdbc;
    this.leads = leads;
    this.connections = connections;
    this.graph = graph;
    this.mapper = mapper;
  }

  public Map<String, Object> dashboard(String orgId) {
    List<Map<String, Object>> campaigns = listCampaigns(orgId);
    List<Map<String, Object>> rows = new ArrayList<>();
    int totalLeads = leads.listLeads(orgId).size();
    Double spendSum = null;
    Long impressionsSum = null;
    Long clicksSum = null;

    for (Map<String, Object> c : campaigns) {
      Map<String, Object> row = insightsForCampaign(orgId, c);
      rows.add(row);
      if (row.get("spend") instanceof Number n) {
        spendSum = (spendSum == null ? 0 : spendSum) + n.doubleValue();
      }
      if (row.get("impressions") instanceof Number n) {
        impressionsSum = (impressionsSum == null ? 0 : impressionsSum) + n.longValue();
      }
      if (row.get("clicks") instanceof Number n) {
        clicksSum = (clicksSum == null ? 0 : clicksSum) + n.longValue();
      }
    }

    List<Map<String, Object>> recommendations = new ArrayList<>();
    for (Map<String, Object> row : rows) {
      if ("unavailable".equals(row.get("status"))) {
        recommendations.add(
            Map.of(
                "campaignId",
                row.get("campaignId"),
                "recommendation",
                "Connect Meta insights or wait for delivery data — metrics unavailable.",
                "evidence",
                row.getOrDefault("unavailableReason", "no_provider_data"),
                "assumption",
                "No spend/CTR invented."));
      } else if (row.get("ctr") instanceof Number ctr && ctr.doubleValue() < 0.005) {
        recommendations.add(
            Map.of(
                "campaignId",
                row.get("campaignId"),
                "recommendation",
                "Review creatives — CTR appears low relative to typical real-estate feed ads.",
                "evidence",
                "ctr=" + ctr,
                "assumption",
                "Comparison is heuristic, not a Meta guarantee."));
      }
    }

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("campaigns", rows);
    out.put("leadsTotal", totalLeads);
    out.put("spendTotal", spendSum);
    out.put("impressionsTotal", impressionsSum);
    out.put("clicksTotal", clicksSum);
    out.put("byProperty", propertyPerformance(orgId, rows));
    out.put("byAgent", agentConversion(orgId));
    out.put(
        "roi",
        Map.of(
            "available",
            false,
            "reason",
            "Revenue attribution not configured — ROI unavailable"));
    out.put("recommendations", recommendations);
    out.put(
        "note",
        "Null or unavailable fields mean provider data was not returned. Nothing is fabricated.");
    return out;
  }

  private List<Map<String, Object>> propertyPerformance(
      String orgId, List<Map<String, Object>> campaignRows) {
    Map<String, Map<String, Object>> byProp = new LinkedHashMap<>();
    for (Map<String, Object> row : campaignRows) {
      String prop =
          row.get("propertyId") == null || String.valueOf(row.get("propertyId")).isBlank()
              ? "unassigned"
              : String.valueOf(row.get("propertyId"));
      Map<String, Object> agg =
          byProp.computeIfAbsent(
              prop,
              k -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("propertyId", k);
                m.put("campaigns", 0);
                m.put("leads", 0L);
                m.put("spend", null);
                m.put("impressions", null);
                m.put("clicks", null);
                return m;
              });
      agg.put("campaigns", ((Number) agg.get("campaigns")).intValue() + 1);
      if (row.get("leads") instanceof Number n) {
        agg.put("leads", ((Number) agg.get("leads")).longValue() + n.longValue());
      }
      if (row.get("spend") instanceof Number n) {
        double prev = agg.get("spend") instanceof Number p ? p.doubleValue() : 0;
        agg.put("spend", prev + n.doubleValue());
      }
      if (row.get("impressions") instanceof Number n) {
        long prev = agg.get("impressions") instanceof Number p ? p.longValue() : 0L;
        agg.put("impressions", prev + n.longValue());
      }
      if (row.get("clicks") instanceof Number n) {
        long prev = agg.get("clicks") instanceof Number p ? p.longValue() : 0L;
        agg.put("clicks", prev + n.longValue());
      }
    }
    // Also fold leads that have property_id even without campaigns.
    for (var lead : leads.listLeads(orgId)) {
      if (lead.propertyId() == null || lead.propertyId().isBlank()) continue;
      Map<String, Object> agg =
          byProp.computeIfAbsent(
              lead.propertyId(),
              k -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("propertyId", k);
                m.put("campaigns", 0);
                m.put("leads", 0L);
                m.put("spend", null);
                m.put("impressions", null);
                m.put("clicks", null);
                return m;
              });
      // Avoid double-count when already counted via campaign lead filter — only add unattributed.
      if (lead.campaignId() == null || lead.campaignId().isBlank()) {
        agg.put("leads", ((Number) agg.get("leads")).longValue() + 1);
      }
    }
    return new ArrayList<>(byProp.values());
  }

  private List<Map<String, Object>> agentConversion(String orgId) {
    Map<String, long[]> buckets = new LinkedHashMap<>();
    for (var lead : leads.listLeads(orgId)) {
      String agent =
          lead.assignedUserId() == null || lead.assignedUserId().isBlank()
              ? "unassigned"
              : lead.assignedUserId();
      long[] b = buckets.computeIfAbsent(agent, k -> new long[2]);
      b[0]++;
      if ("won".equalsIgnoreCase(lead.stage())) {
        b[1]++;
      }
    }
    List<Map<String, Object>> out = new ArrayList<>();
    for (var e : buckets.entrySet()) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("agentUserId", e.getKey());
      m.put("leads", e.getValue()[0]);
      m.put("won", e.getValue()[1]);
      m.put(
          "conversionRate",
          e.getValue()[0] == 0 ? null : (double) e.getValue()[1] / (double) e.getValue()[0]);
      out.add(m);
    }
    return out;
  }

  private Map<String, Object> insightsForCampaign(String orgId, Map<String, Object> campaign) {
    String campaignId = String.valueOf(campaign.get("id"));
    String metaCampaignId =
        campaign.get("metaCampaignId") == null
            ? null
            : String.valueOf(campaign.get("metaCampaignId"));
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("campaignId", campaignId);
    row.put("name", campaign.get("name"));
    row.put("propertyId", campaign.get("propertyId"));
    row.put("metaCampaignId", metaCampaignId);

    long leadCount =
        leads.listLeads(orgId).stream()
            .filter(l -> campaignId.equals(l.campaignId()) || (metaCampaignId != null && metaCampaignId.equals(l.campaignId())))
            .count();
    row.put("leads", leadCount);

    if (metaCampaignId == null || metaCampaignId.isBlank() || metaCampaignId.startsWith("demo_")) {
      row.put("status", "unavailable");
      row.put("unavailableReason", "No live Meta campaign id");
      row.put("spend", null);
      row.put("impressions", null);
      row.put("clicks", null);
      row.put("ctr", null);
      row.put("cpc", null);
      row.put("costPerLead", null);
      cache(orgId, campaignId, metaCampaignId, row, null, "No live Meta campaign id");
      return row;
    }

    var secrets = connections.findSecrets(orgId);
    if (secrets.isEmpty()) {
      row.put("status", "unavailable");
      row.put("unavailableReason", "Meta not connected");
      cache(orgId, campaignId, metaCampaignId, row, null, "Meta not connected");
      return row;
    }

    try {
      // Account-level insights exist; campaign-level may return empty until delivery.
      String act = secrets.get().adAccountId();
      JsonNode insights = graph.getInsights(secrets.get().accessToken(), act, "last_30d");
      JsonNode data = insights.path("data");
      if (!data.isArray() || data.isEmpty()) {
        row.put("status", "unavailable");
        row.put("unavailableReason", "Meta returned no insights yet");
        cache(
            orgId,
            campaignId,
            metaCampaignId,
            row,
            insights.toString(),
            "Meta returned no insights yet");
        return row;
      }
      // Prefer matching campaign id when present in breakdown; else mark campaign-specific as unavailable
      JsonNode first = data.get(0);
      boolean campaignMatched = false;
      for (JsonNode n : data) {
        if (metaCampaignId.equals(n.path("campaign_id").asText())) {
          first = n;
          campaignMatched = true;
          break;
        }
      }
      if (!campaignMatched && data.size() > 1) {
        row.put("status", "unavailable");
        row.put(
            "unavailableReason",
            "Account insights available but campaign-level breakdown not returned");
        row.put("spend", null);
        row.put("impressions", null);
        row.put("clicks", null);
        row.put("ctr", null);
        row.put("cpc", null);
        row.put("costPerLead", null);
        cache(
            orgId,
            campaignId,
            metaCampaignId,
            row,
            insights.toString(),
            String.valueOf(row.get("unavailableReason")));
        return row;
      }
      double spend = first.path("spend").asDouble(Double.NaN);
      long impressions = first.path("impressions").asLong(0);
      long clicks = first.path("clicks").asLong(0);
      double ctr = first.path("ctr").asDouble(Double.NaN);
      double cpc = first.path("cpc").asDouble(Double.NaN);
      row.put("status", "ok");
      row.put("spend", Double.isNaN(spend) ? null : spend);
      row.put("impressions", impressions);
      row.put("clicks", clicks);
      row.put("ctr", Double.isNaN(ctr) ? null : ctr / 100.0);
      row.put("cpc", Double.isNaN(cpc) ? null : cpc);
      row.put(
          "costPerLead",
          leadCount > 0 && !Double.isNaN(spend) ? spend / leadCount : null);
      if (!campaignMatched) {
        row.put(
            "note",
            "Metrics reflect ad account insights (single row) — not a guaranteed campaign split");
      }
      cache(orgId, campaignId, metaCampaignId, row, insights.toString(), null);
      return row;
    } catch (Exception e) {
      row.put("status", "unavailable");
      row.put("unavailableReason", "Meta insights fetch failed");
      cache(orgId, campaignId, metaCampaignId, row, null, "Meta insights fetch failed");
      return row;
    }
  }

  private void cache(
      String orgId,
      String campaignId,
      String metaCampaignId,
      Map<String, Object> row,
      String raw,
      String unavailable) {
    try {
      jdbc.update(
          """
          INSERT INTO lo_campaign_insights_cache
            (id, org_id, campaign_id, meta_campaign_id, spend, impressions, clicks, ctr, cpc,
             leads_count, cost_per_lead, raw_json, unavailable_reason, fetched_at)
          VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now())
          ON CONFLICT (org_id, campaign_id) DO UPDATE SET
            spend = EXCLUDED.spend,
            impressions = EXCLUDED.impressions,
            clicks = EXCLUDED.clicks,
            ctr = EXCLUDED.ctr,
            cpc = EXCLUDED.cpc,
            leads_count = EXCLUDED.leads_count,
            cost_per_lead = EXCLUDED.cost_per_lead,
            raw_json = EXCLUDED.raw_json,
            unavailable_reason = EXCLUDED.unavailable_reason,
            fetched_at = now()
          """,
          UUID.randomUUID().toString(),
          orgId,
          campaignId,
          metaCampaignId,
          row.get("spend"),
          row.get("impressions"),
          row.get("clicks"),
          row.get("ctr"),
          row.get("cpc"),
          row.get("leads"),
          row.get("costPerLead"),
          raw,
          unavailable);
    } catch (Exception ignored) {
    }
  }

  private List<Map<String, Object>> listCampaigns(String orgId) {
    try {
      return jdbc.query(
          """
          SELECT id, name, meta_campaign_id AS "metaCampaignId", geo, local_campaign_id
          FROM lo_meta_launch_plans
          WHERE org_id = ?
          ORDER BY created_at DESC
          LIMIT 50
          """,
          (rs, i) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", rs.getString("id"));
            m.put("name", rs.getString("name"));
            m.put("metaCampaignId", rs.getString("metaCampaignId"));
            // Launch plans do not store property_id; property performance uses lead.property_id.
            m.put("propertyId", null);
            m.put("geo", rs.getString("geo"));
            m.put("localCampaignId", rs.getString("local_campaign_id"));
            return m;
          },
          orgId);
    } catch (Exception e) {
      return List.of();
    }
  }
}
