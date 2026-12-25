package com.leadorbit.meta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.MetaCacheStore;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class MetaResultsCacheTest {

  private CampaignOverviewService overview;
  private MetaPerformanceService performance;
  private LeadStore leads;
  private MetaResultsCache cache;

  private static JdbcTemplate db(boolean withTable) {
    var jdbc =
        new JdbcTemplate(
            new DriverManagerDataSource("jdbc:h2:mem:cache_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", ""));
    if (withTable) {
      jdbc.execute(
          "CREATE TABLE lo_meta_cache (org_id VARCHAR(64) NOT NULL, cache_key VARCHAR(128) NOT NULL,"
              + " payload CLOB NOT NULL, fetched_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL,"
              + " PRIMARY KEY (org_id, cache_key))");
    }
    return jdbc;
  }

  @BeforeEach
  void setUp() {
    overview = mock(CampaignOverviewService.class);
    performance = mock(MetaPerformanceService.class);
    leads = mock(LeadStore.class);
    when(leads.listLaunchPlans("o1")).thenReturn(List.of(plan("c1")));
    when(leads.funnelByCampaign("o1")).thenReturn(Map.of("c1", new LeadStore.Funnel(3, 2, 1, 0)));
    cache = build(true);
  }

  private MetaResultsCache build(boolean withTable) {
    return new MetaResultsCache(
        overview, performance, new MetaCacheStore(db(withTable)), leads, new ObjectMapper(), 15, 20);
  }

  private static Map<String, Object> liveOverview(String... ids) {
    Map<String, Object> items = new HashMap<>();
    for (String id : ids) items.put(id, new HashMap<>(Map.of("phase", "live", "leads", 0)));
    return new HashMap<>(Map.of("items", items, "live", true));
  }

  @Test
  void secondViewIsServedFromTheSavedCopyWithFreshLeadCounts() throws Exception {
    when(overview.overview("o1")).thenReturn(liveOverview("c1"));

    Map<String, Object> first = cache.overview("o1", false);
    Map<String, Object> second = cache.overview("o1", false);

    verify(overview, times(1)).overview("o1");
    assertEquals(false, first.get("fromCache"));
    assertEquals(true, second.get("fromCache"));
    assertTrue(second.get("cachedAt") instanceof String);
    // Lead counts come from our database, not the saved copy.
    Map<?, ?> row = (Map<?, ?>) ((Map<?, ?>) second.get("items")).get("c1");
    assertEquals(3, row.get("leads"));
    assertEquals(1, ((Map<?, ?>) row.get("funnel")).get("siteVisits"));
  }

  @Test
  void refreshAndInvalidateReadMetaAgain() throws Exception {
    when(overview.overview("o1")).thenReturn(liveOverview("c1"));
    cache.overview("o1", false);
    cache.overview("o1", true);
    cache.invalidate("o1", "c1");
    cache.overview("o1", false);
    verify(overview, times(3)).overview("o1");
  }

  @Test
  void aNewOrDeletedCampaignMakesTheSavedListStale() throws Exception {
    when(overview.overview("o1")).thenReturn(liveOverview("c1"));
    cache.overview("o1", false);
    when(leads.listLaunchPlans("o1")).thenReturn(List.of(plan("c1"), plan("c2")));
    when(overview.overview("o1")).thenReturn(liveOverview("c1", "c2"));
    Map<String, Object> out = cache.overview("o1", false);
    verify(overview, times(2)).overview("o1");
    assertEquals(2, ((Map<?, ?>) out.get("items")).size());
  }

  @Test
  void unreadableMetaAnswersAndOneTimeNotesAreNotSaved() throws Exception {
    Map<String, Object> notLive = liveOverview("c1");
    notLive.put("live", false);
    when(overview.overview("o1")).thenReturn(notLive);
    cache.overview("o1", false);
    cache.overview("o1", false);
    verify(overview, times(2)).overview("o1");

    Map<String, Object> withNote = liveOverview("c1");
    withNote.put("removed", 1);
    when(overview.overview("o1")).thenReturn(withNote);
    assertEquals(1, cache.overview("o1", true).get("removed"));
    assertNull(cache.overview("o1", false).get("removed"));
  }

  @Test
  void whenMetaFailsAnOlderCopyIsShownWithANote() throws Exception {
    when(performance.performance("o1", "c1")).thenReturn(new HashMap<>(Map.of("demo", false, "spend", 120)));
    cache.performance("o1", "c1", false);
    when(performance.performance("o1", "c1")).thenThrow(new IllegalStateException("Meta down"));

    Map<String, Object> out = cache.performance("o1", "c1", true);
    assertEquals(120, out.get("spend"));
    assertEquals(3, out.get("leads"));
    assertTrue(String.valueOf(out.get("staleWarning")).startsWith("Couldn't reach Meta"));
  }

  @Test
  void withoutASavedCopyAMetaFailureIsReported() throws Exception {
    when(performance.performance("o1", "c1")).thenThrow(new IllegalStateException("Meta down"));
    assertThrows(IllegalStateException.class, () -> cache.performance("o1", "c1", false));
  }

  @Test
  void beforeTheMigrationPagesStillReadMetaLive() throws Exception {
    MetaResultsCache noTable = build(false);
    when(overview.overview("o1")).thenReturn(liveOverview("c1"));
    noTable.overview("o1", false);
    Map<String, Object> second = noTable.overview("o1", false);
    verify(overview, times(2)).overview("o1");
    assertFalse((Boolean) second.get("fromCache"));
  }

  @Test
  void backgroundRefreshReadsRunningCampaignsOnly() throws Exception {
    Map<String, Object> items = new HashMap<>();
    items.put("c1", new HashMap<>(Map.of("phase", "live")));
    items.put("c2", new HashMap<>(Map.of("phase", "paused")));
    when(leads.listLaunchPlans("o1")).thenReturn(List.of(plan("c1"), plan("c2")));
    when(leads.orgsWithCampaigns()).thenReturn(List.of("o1"));
    when(overview.overview("o1")).thenReturn(new HashMap<>(Map.of("items", items, "live", true)));
    when(performance.performance("o1", "c1")).thenReturn(new HashMap<>(Map.of("demo", false)));

    cache.refreshAll();

    verify(performance, times(1)).performance("o1", "c1");
    verify(performance, times(0)).performance("o1", "c2");
  }

  private static LeadStore.LaunchPlan plan(String id) {
    return new LeadStore.LaunchPlan(
        "id-" + id, "o1", null, "Plan " + id, "Una", 500.0, "INR", null, id, "as-" + id, "ad-" + id,
        "active", "2026-12-20T08:00:00Z");
  }
}
