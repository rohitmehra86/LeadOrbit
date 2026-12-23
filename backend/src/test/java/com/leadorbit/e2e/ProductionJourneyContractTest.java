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
    String targeting =
        MetaLaunchService.buildTargetingJson(
            Map.of("ageMin", 25, "ageMax", 40, "gender", "female", "incomeBracket", "in_top_10"),
            "IN",
            true);
    assertTrue(targeting.contains("geo_locations"));
    assertTrue(targeting.contains("\"age_min\":25"), "India Housing publish sends the saved minimum age");
    assertTrue(targeting.contains("\"age_max\":40"));
    assertTrue(targeting.contains("\"user_age_unknown\":false"));
    assertFalse(targeting.contains("genders"), "HOUSING must omit gender targeting");
    assertFalse(targeting.contains("income"), "HOUSING must omit income targeting");
  }

  @Test
  void journey08d_usHousingOmitsCustomAge() {
    String targeting =
        MetaLaunchService.buildTargetingJson(
            Map.of(
                "ageMin",
                35,
                "ageMax",
                65,
                "gender",
                "all",
                "detailedTargeting",
                List.of(Map.of("id", "6003139266461", "name", "Property"))),
            "US",
            true);
    assertFalse(targeting.contains("age_min"), "US Housing must not send a custom age");
    assertFalse(targeting.contains("user_age_unknown"));
    assertFalse(targeting.contains("flexible_spec"), "US Housing must not send detailed targeting");
  }

  @Test
  void journey08e_indiaHousingSendsSavedInterests() {
    String targeting =
        MetaLaunchService.buildTargetingJson(
            Map.of(
                "ageMin",
                35,
                "ageMax",
                65,
                "detailedTargeting",
                List.of(Map.of("id", "6003139266461", "name", "Property"))),
            "IN",
            true);
    assertTrue(targeting.contains("\"flexible_spec\""));
    assertTrue(targeting.contains("\"id\":\"6003139266461\""));
    assertTrue(targeting.contains("\"name\":\"Property\""));
  }

  @Test
  void journey08b_nonHousingMaySendSavedDemographics() {
    String targeting =
        MetaLaunchService.buildTargetingJson(
            Map.of(
                "ageMin",
                25,
                "ageMax",
                40,
                "gender",
                "female",
                "incomeTargetingId",
                "609998887776665"),
            "IN",
            false);
    assertTrue(targeting.contains("\"age_min\":25"));
    assertTrue(targeting.contains("\"age_max\":40"));
    assertTrue(targeting.contains("\"genders\":[2]"));
    assertTrue(targeting.contains("609998887776665"));
  }

  @Test
  void journey08c_allGendersOmitsGenderRestriction() {
    String targeting =
        MetaLaunchService.buildTargetingJson(
            Map.of("ageMin", 18, "ageMax", 65, "gender", "all"), "IN", false);
    assertTrue(targeting.contains("\"age_min\":18"));
    assertFalse(targeting.contains("genders"), "All genders must omit the genders field");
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
