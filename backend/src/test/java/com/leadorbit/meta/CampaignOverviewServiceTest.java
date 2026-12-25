package com.leadorbit.meta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.MetaConnectionStore;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class CampaignOverviewServiceTest {

  private static final Instant NOW = Instant.parse("2026-12-15T10:00:00Z");
  private static final ObjectMapper JSON = new ObjectMapper();

  @Test
  void phaseReadsLikeAUserWould() {
    Instant future = NOW.plusSeconds(86400);
    assertEquals("not_live", CampaignOverviewService.phase("PAUSED", "CAMPAIGN_PAUSED", future, 0, NOW));
    assertEquals("not_live", CampaignOverviewService.phase("PAUSED", "PENDING_REVIEW", null, 0, NOW));
    assertEquals("paused", CampaignOverviewService.phase("PAUSED", "CAMPAIGN_PAUSED", null, 120, NOW));
    assertEquals("in_review", CampaignOverviewService.phase("ACTIVE", "PENDING_REVIEW", future, 0, NOW));
    assertEquals("live", CampaignOverviewService.phase("ACTIVE", "ACTIVE", future, 50, NOW));
    assertEquals("paused", CampaignOverviewService.phase("ACTIVE", "ADSET_PAUSED", null, 0, NOW));
    assertEquals("rejected", CampaignOverviewService.phase("ACTIVE", "DISAPPROVED", null, 0, NOW));
    assertEquals("rejected", CampaignOverviewService.phase("PAUSED", "WITH_ISSUES", null, 0, NOW));
    assertEquals("ended", CampaignOverviewService.phase("ACTIVE", "ACTIVE", NOW.minusSeconds(60), 10, NOW));
  }

  @Test
  void reviewIsIndependentOfTheSwitch() {
    assertEquals("pending", CampaignOverviewService.review("PENDING_REVIEW"));
    assertEquals("approved", CampaignOverviewService.review("ACTIVE"));
    assertEquals("rejected", CampaignOverviewService.review("DISAPPROVED"));
    assertNull(CampaignOverviewService.review("CAMPAIGN_PAUSED"));
    assertNull(CampaignOverviewService.review(null));
  }

  @Test
  void summarizeReadsThumbnailPlacementsBudgetAndSpend() throws Exception {
    JsonNode ad =
        JSON.readTree(
            """
            {"effective_status":"ACTIVE",
             "creative":{"thumbnail_url":"https://t/1.jpg"},
             "campaign":{"status":"ACTIVE"},
             "adset":{"start_time":"2026-12-15T13:58:00+0530","end_time":"2027-01-06T21:00:00+0530",
                      "daily_budget":"50000",
                      "targeting":{"publisher_platforms":["facebook","instagram"],
                        "geo_locations":{"custom_locations":[{"latitude":30.6,"longitude":76.8,"radius":18,"distance_unit":"kilometer"}]}}},
             "insights":{"data":[{"spend":"123.45","impressions":"900","reach":"700"}]}}
            """);
    Map<String, Object> s = CampaignOverviewService.summarize(ad, NOW);
    assertEquals("live", s.get("phase"));
    assertEquals("https://t/1.jpg", s.get("thumbnailUrl"));
    assertEquals(List.of("facebook", "instagram"), s.get("placements"));
    assertEquals(500.0, s.get("budgetAmount"));
    assertEquals("daily", s.get("budgetType"));
    assertEquals(123.45, s.get("spend"));
    assertEquals(900L, s.get("impressions"));
    assertEquals(1, s.get("areaCount"));
    assertEquals(18.0, s.get("radiusKm"));
    assertEquals("2026-12-15T08:28:00Z", s.get("startTime"));
  }

  @Test
  void summarizeDoesNotUseBudgetWhenMetaOmitsSpend() throws Exception {
    JsonNode ad =
        JSON.readTree(
            """
            {"effective_status":"ACTIVE","campaign":{"status":"ACTIVE"},
             "adset":{"daily_budget":"30000"},
             "insights":{"data":[{"impressions":"190","reach":"190"}]}}
            """);
    Map<String, Object> s = CampaignOverviewService.summarize(ad, NOW);
    assertEquals(300.0, s.get("budgetAmount"));
    assertNull(s.get("spend"));
  }

  @Test
  void summarizeReadsLinkClicksResultsBudgetSpendAndLeavesMissingMetricsEmpty() throws Exception {
    JsonNode ad =
        JSON.readTree(
            """
            {"effective_status":"ACTIVE",
             "campaign":{"status":"ACTIVE",
               "insights":{"data":[{"spend":"240.00","inline_link_clicks":"12",
                 "cost_per_inline_link_click":"20.00",
                 "actions":[{"action_type":"onsite_conversion.messaging_conversation_started_7d","value":"3"}],
                 "cost_per_action_type":[{"action_type":"onsite_conversion.messaging_conversation_started_7d","value":"80.00"}]}]}},
             "adset":{"daily_budget":"50000","optimization_goal":"CONVERSATIONS","destination_type":"WHATSAPP"}}
            """);
    Map<String, Object> s = CampaignOverviewService.summarize(ad, NOW);
    assertEquals(500.0, s.get("budgetAmount"));
    assertEquals(240.0, s.get("spend"));
    assertEquals(12L, s.get("linkClicks"));
    assertEquals(20.0, s.get("costPerLinkClick"));
    assertEquals(3L, s.get("results"));
    assertEquals(80.0, s.get("costPerResult"));
    assertEquals("Messaging conversations", s.get("resultLabel"));

    JsonNode empty =
        JSON.readTree(
            """
            {"effective_status":"ACTIVE","campaign":{"status":"ACTIVE"},
             "adset":{"daily_budget":"50000","optimization_goal":"CONVERSATIONS","destination_type":"WHATSAPP"},
             "insights":{"data":[]}}
            """);
    Map<String, Object> missing = CampaignOverviewService.summarize(empty, NOW);
    assertEquals(500.0, missing.get("budgetAmount"));
    assertNull(missing.get("spend"));
    assertNull(missing.get("linkClicks"));
    assertNull(missing.get("costPerLinkClick"));
    assertNull(missing.get("results"));
    assertNull(missing.get("costPerResult"));
  }

  @Test
  void summarizeWithoutInsightsLeavesSpendUnknown() throws Exception {
    JsonNode ad = JSON.readTree("{\"effective_status\":\"CAMPAIGN_PAUSED\",\"campaign\":{\"status\":\"PAUSED\"}}");
    Map<String, Object> s = CampaignOverviewService.summarize(ad, NOW);
    assertEquals("not_live", s.get("phase"));
    assertNull(s.get("spend"));
    assertNull(s.get("linkClicks"));
    assertNull(s.get("results"));
    assertEquals(List.of(), s.get("placements"));
  }

  @Test
  void overviewFallsBackOneByOneWhenTheBatchFails() throws Exception {
    LeadStore leads = mock(LeadStore.class);
    MetaConnectionStore connections = mock(MetaConnectionStore.class);
    MetaGraphClient graph = mock(MetaGraphClient.class);
    when(leads.listLaunchPlans("o1"))
        .thenReturn(
            List.of(
                plan("c1", "ad1", "created_paused"),
                plan("c2", "ad2", "active"),
                plan("demo_3", "demo_ad", "demo_paused")));
    when(leads.countLeadsByCampaign("o1")).thenReturn(Map.of("c2", 4));
    when(connections.findSecrets("o1")).thenReturn(Optional.of(conn()));
    when(graph.getMany(any(), anyString(), anyString())).thenThrow(new IllegalStateException("ad2 deleted"));
    when(graph.getObject(eq("ad1"), anyString(), anyString()))
        .thenReturn(JSON.readTree("{\"effective_status\":\"PENDING_REVIEW\",\"campaign\":{\"status\":\"PAUSED\"}}"));
    when(graph.getObject(eq("ad2"), anyString(), anyString())).thenThrow(new IllegalStateException("gone"));

    CampaignOverviewService svc = new CampaignOverviewService(leads, connections, graph);
    Map<String, Object> out = svc.overview("o1");

    @SuppressWarnings("unchecked")
    Map<String, Map<String, Object>> items = (Map<String, Map<String, Object>>) out.get("items");
    assertEquals(3, items.size());
    assertEquals("not_live", items.get("c1").get("phase"));
    assertEquals("pending", items.get("c1").get("review"));
    assertEquals(true, items.get("c1").get("live"));
    // Unreadable on Meta: keeps the locally saved phase and lead count.
    assertEquals("live", items.get("c2").get("phase"));
    assertEquals(false, items.get("c2").get("live"));
    assertEquals(4, items.get("c2").get("leads"));
    assertEquals("not_live", items.get("demo_3").get("phase"));
    assertTrue(String.valueOf(out.get("warning")).contains("Some campaigns"));
    assertEquals("adileadparmar", out.get("instagram"));
  }

  @Test
  void overviewWithoutMetaConnectionIsLocalOnly() throws Exception {
    LeadStore leads = mock(LeadStore.class);
    MetaConnectionStore connections = mock(MetaConnectionStore.class);
    MetaGraphClient graph = mock(MetaGraphClient.class);
    when(leads.listLaunchPlans("o1")).thenReturn(List.of(plan("c1", "ad1", "created_paused")));
    when(leads.countLeadsByCampaign("o1")).thenReturn(Map.of());
    when(connections.findSecrets("o1")).thenReturn(Optional.empty());

    Map<String, Object> out = new CampaignOverviewService(leads, connections, graph).overview("o1");
    assertFalse((Boolean) out.get("live"));
    verify(graph, never()).getMany(any(), anyString(), anyString());
  }

  @Test
  void activatingTurnsOnAdSetAndAdBeforeTheCampaign() throws Exception {
    LeadStore leads = mock(LeadStore.class);
    MetaConnectionStore connections = mock(MetaConnectionStore.class);
    MetaGraphClient graph = mock(MetaGraphClient.class);
    when(connections.findSecrets("o1")).thenReturn(Optional.of(conn()));
    when(leads.findLaunchPlan("o1", "c1"))
        .thenReturn(Optional.of(Map.of("metaAdsetId", "as1", "metaAdId", "ad1")));
    MetaLaunchService launch =
        new MetaLaunchService(connections, leads, graph, null, null, null, null);

    launch.setCampaignStatus("o1", "c1", "ACTIVE", true);

    var order = inOrder(graph);
    order.verify(graph).updateObject("as1", "tok", Map.of("status", "ACTIVE"));
    order.verify(graph).updateObject("ad1", "tok", Map.of("status", "ACTIVE"));
    order.verify(graph).updateObject("c1", "tok", Map.of("status", "ACTIVE"));
    verify(leads).updateLaunchPlanStatus("o1", "c1", "active");
  }

  @Test
  void pausingOnlyTouchesTheCampaign() throws Exception {
    LeadStore leads = mock(LeadStore.class);
    MetaConnectionStore connections = mock(MetaConnectionStore.class);
    MetaGraphClient graph = mock(MetaGraphClient.class);
    when(connections.findSecrets("o1")).thenReturn(Optional.of(conn()));
    MetaLaunchService launch =
        new MetaLaunchService(connections, leads, graph, null, null, null, null);

    launch.setCampaignStatus("o1", "c1", "PAUSED", false);

    verify(graph).updateObject("c1", "tok", Map.of("status", "PAUSED"));
    verify(graph, never()).updateObject(eq("as1"), anyString(), any());
    verify(leads, never()).findLaunchPlan(anyString(), anyString());
  }

  @Test
  void campaignsDeletedOrRenamedInAdsManagerAreSyncedHere() throws Exception {
    LeadStore leads = mock(LeadStore.class);
    MetaConnectionStore connections = mock(MetaConnectionStore.class);
    MetaGraphClient graph = mock(MetaGraphClient.class);
    when(leads.listLaunchPlans("o1"))
        .thenReturn(List.of(plan("c1", "ad1", "active"), plan("c2", "ad2", "active"), plan("c3", "ad3", "active"), plan("c4", "ad4", "active")));
    when(leads.countLeadsByCampaign("o1")).thenReturn(Map.of());
    when(connections.findSecrets("o1")).thenReturn(Optional.of(conn()));
    when(graph.getMany(any(), anyString(), anyString())).thenThrow(new IllegalStateException("batch failed"));
    // c1 renamed in Ads Manager, c2 deleted there (Meta still returns it as DELETED).
    when(graph.getObject(eq("ad1"), anyString(), anyString()))
        .thenReturn(JSON.readTree("{\"effective_status\":\"ACTIVE\",\"campaign\":{\"name\":\"New name\",\"status\":\"ACTIVE\"}}"));
    when(graph.getObject(eq("ad2"), anyString(), anyString()))
        .thenReturn(JSON.readTree("{\"effective_status\":\"DELETED\",\"campaign\":{\"effective_status\":\"DELETED\"}}"));
    // c3: the ad no longer exists and neither does the campaign.
    String missing = "Meta ad3: Object with ID 'x' does not exist (code=100 subcode=33)";
    when(graph.getObject(eq("ad3"), anyString(), anyString())).thenThrow(new IllegalStateException(missing));
    when(graph.getObject(eq("c3"), anyString(), anyString())).thenThrow(new IllegalStateException(missing));
    // c4: only its first ad was deleted; the campaign still runs, so it stays.
    when(graph.getObject(eq("ad4"), anyString(), anyString())).thenThrow(new IllegalStateException(missing));
    when(graph.getObject(eq("c4"), anyString(), anyString())).thenReturn(JSON.readTree("{\"effective_status\":\"ACTIVE\"}"));

    Map<String, Object> out = new CampaignOverviewService(leads, connections, graph).overview("o1");

    @SuppressWarnings("unchecked")
    Map<String, Map<String, Object>> items = (Map<String, Map<String, Object>>) out.get("items");
    assertEquals(List.of("c1", "c4"), List.copyOf(items.keySet()));
    assertEquals(2, out.get("removed"));
    assertEquals("New name", items.get("c1").get("name"));
    verify(leads).updateLaunchPlanDetails("o1", "c1", "New name", null, null, null, null);
    verify(leads).updateLaunchPlanStatus("o1", "c2", "deleted");
    verify(leads).updateLaunchPlanStatus("o1", "c3", "deleted");
    verify(leads, never()).updateLaunchPlanStatus("o1", "c4", "deleted");
  }

  @Test
  void deletingRemovesTheCampaignOnMetaThenHere() throws Exception {
    LeadStore leads = mock(LeadStore.class);
    MetaConnectionStore connections = mock(MetaConnectionStore.class);
    MetaGraphClient graph = mock(MetaGraphClient.class);
    when(connections.findSecrets("o1")).thenReturn(Optional.of(conn()));
    when(leads.findLaunchPlan("o1", "c1")).thenReturn(Optional.of(Map.of("status", "active")));
    MetaCampaignEditService svc = new MetaCampaignEditService(connections, leads, graph, JSON);

    assertTrue(svc.delete("o1", "c1"));
    var order = inOrder(graph, leads);
    order.verify(graph).deleteObjectOrThrow("c1", "tok");
    order.verify(leads).updateLaunchPlanStatus("o1", "c1", "deleted");
  }

  @Test
  void deletingSomethingAlreadyDeletedInAdsManagerJustCatchesUp() throws Exception {
    LeadStore leads = mock(LeadStore.class);
    MetaConnectionStore connections = mock(MetaConnectionStore.class);
    MetaGraphClient graph = mock(MetaGraphClient.class);
    when(connections.findSecrets("o1")).thenReturn(Optional.of(conn()));
    when(leads.findLaunchPlan("o1", "c1")).thenReturn(Optional.of(Map.of("status", "active")));
    org.mockito.Mockito.doThrow(new IllegalStateException("Meta c1: does not exist (code=100 subcode=33)"))
        .when(graph).deleteObjectOrThrow("c1", "tok");
    when(graph.getObject(eq("act_1"), anyString(), anyString())).thenReturn(JSON.readTree("{\"id\":\"act_1\"}"));
    MetaCampaignEditService svc = new MetaCampaignEditService(connections, leads, graph, JSON);

    assertFalse(svc.delete("o1", "c1"));
    verify(leads).updateLaunchPlanStatus("o1", "c1", "deleted");
  }

  @Test
  void aMetaRefusalLeavesTheCampaignInLeadOrbit() throws Exception {
    LeadStore leads = mock(LeadStore.class);
    MetaConnectionStore connections = mock(MetaConnectionStore.class);
    MetaGraphClient graph = mock(MetaGraphClient.class);
    when(connections.findSecrets("o1")).thenReturn(Optional.of(conn()));
    when(leads.findLaunchPlan("o1", "c1")).thenReturn(Optional.of(Map.of("status", "active")));
    org.mockito.Mockito.doThrow(new IllegalStateException("Meta c1: Permissions error (code=200)"))
        .when(graph).deleteObjectOrThrow("c1", "tok");
    MetaCampaignEditService svc = new MetaCampaignEditService(connections, leads, graph, JSON);

    IllegalStateException e = org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> svc.delete("o1", "c1"));
    assertTrue(e.getMessage().startsWith("Meta couldn't delete this campaign"));
    verify(leads, never()).updateLaunchPlanStatus(anyString(), anyString(), anyString());
  }

  private static LeadStore.LaunchPlan plan(String campaignId, String adId, String status) {
    return new LeadStore.LaunchPlan(
        "id-" + campaignId, "o1", null, "Plan " + campaignId, "Zirakpur", 500.0, "INR", null,
        campaignId, "as-" + campaignId, adId, status, "2026-12-15T08:00:00Z");
  }

  private static MetaConnectionStore.Connection conn() {
    return new MetaConnectionStore.Connection(
        "o1", "tok", "act_1", "page1", "px1", null, null, null, null, "1784", "adileadparmar", null,
        "user", null, null, null, null);
  }
}
