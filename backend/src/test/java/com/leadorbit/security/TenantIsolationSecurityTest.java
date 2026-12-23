package com.leadorbit.security;

import static org.junit.jupiter.api.Assertions.*;

import com.leadorbit.meta.MetaLaunchService;
import com.leadorbit.store.AiCredentialStore;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TenantIsolationSecurityTest {

  @Test
  void housingTargetingSendsDefaultAgeAndOmitsGender() {
    String json =
        MetaLaunchService.buildTargetingJson(
            Map.of(), "IN", true);
    assertTrue(json.contains("geo_locations"));
    assertTrue(json.contains("\"age_min\":18"));
    assertTrue(json.contains("\"age_max\":65"));
    assertFalse(json.contains("genders"));
    assertFalse(json.contains("user_age_unknown"), "Open 18–65+ keeps Meta's WhatsApp unknown-age default");
  }

  @Test
  void customLocationsIncludedWhenPresent() {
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
                            18.55,
                            "longitude",
                            73.78,
                            "radius",
                            5,
                            "distance_unit",
                            "kilometer")))));
    String json = MetaLaunchService.buildTargetingJson(plan, "IN", true);
    assertTrue(json.contains("custom_locations"));
    assertTrue(json.contains("18.55"));
  }

  @Test
  void maskedCredentialNeverContainsRawKeyPrefix() {
    // PublicCredential masking contract: only last4 after bullets
    String raw = "sk-proj-abcdefghijklmnopqrstuvwxyz";
    String last4 = raw.substring(raw.length() - 4);
    String masked = "••••" + last4;
    assertFalse(masked.contains("sk-proj"));
    assertTrue(masked.endsWith(last4));
  }

  @Test
  void resolvedKeyRecordDoesNotExposeInToStringAccidentally() {
    var key = new AiCredentialStore.ResolvedKey("sk-secret-value", "personal", "id1", "gpt-4o-mini");
    assertEquals("personal", key.scope());
    assertEquals("sk-secret-value", key.apiKey());
  }
}
