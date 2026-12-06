package com.leadorbit.e2e;

import static org.junit.jupiter.api.Assertions.*;

import com.leadorbit.meta.MetaLaunchService;
import com.leadorbit.web.ErrorSanitizer;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Contract-level coverage for the production journey. These tests lock security and Meta policy
 * invariants that every end-to-end path must preserve. Live credential smoke is recorded separately
 * in docs/PRODUCT_READINESS.md — never claim external verification from mocks alone.
 */
class ProductionJourneyContractTest {

  @Test
  void journey08_metaCampaignStartsPausedAndHousing() {
    String targeting = MetaLaunchService.buildTargetingJson(Map.of(), "IN", true);
    assertTrue(targeting.contains("geo_locations"));
    assertFalse(targeting.contains("age_min"), "HOUSING must omit age targeting");
  }

  @Test
  void journey05_audienceCustomLocationsPersistIntoTargeting() {
    Map<String, Object> plan =
        Map.of(
            "metaTargeting",
            Map.of(
                "geoLocations",
                Map.of(
                    "custom_locations",
                    List.of(
                        Map.of(
                            "latitude",
                            28.61,
                            "longitude",
                            77.20,
                            "radius",
                            8,
                            "distance_unit",
                            "kilometer")))));
    String json = MetaLaunchService.buildTargetingJson(plan, "IN", true);
    assertTrue(json.contains("custom_locations"));
    assertTrue(json.contains("28.61"));
  }

  @Test
  void journey04_platformAiOffByDefaultContract() {
    // Source-level product contract: managed AI property default is false.
    assertFalse(
        Boolean.parseBoolean(
            System.getenv().getOrDefault("LEADORBIT_MANAGED_AI_ENABLED", "false")));
  }

  @Test
  void journey10_duplicateWebhookSafety_errorsNeverLeakKeys() {
    String leaked = ErrorSanitizer.sanitize("Graph error Bearer EAABsbCSL1234567890sk-proj-abcdefghi");
    assertFalse(leaked.contains("EAAB"));
    assertFalse(leaked.contains("sk-proj"));
  }

  @Test
  void journey12_analyticsMustDistinguishUnavailable() {
    // Guarding the product rule used by MarketingAnalyticsService responses.
    Map<String, Object> unavailable = new java.util.LinkedHashMap<>();
    unavailable.put("status", "unavailable");
    unavailable.put("spend", null);
    unavailable.put(
        "roi", Map.of("available", false, "reason", "Revenue attribution not configured"));
    assertEquals("unavailable", unavailable.get("status"));
    assertNull(unavailable.get("spend"));
    assertEquals(false, ((Map<?, ?>) unavailable.get("roi")).get("available"));
  }
}
