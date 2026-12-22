package com.leadorbit.campaign;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CampaignWizardServiceTest {

  @Test
  void toMetaCtaMapsDealerLabels() {
    assertEquals("SIGN_UP", CampaignWizardService.toMetaCta("Book Now"));
    assertEquals("GET_QUOTE", CampaignWizardService.toMetaCta("Get Quote"));
    assertEquals("LEARN_MORE", CampaignWizardService.toMetaCta("Learn More"));
    assertEquals("CONTACT_US", CampaignWizardService.toMetaCta("Call Now"));
  }

  @Test
  void flatAdTextListsOnlyFilledAreas() {
    assertEquals(
        "Carpet 650–1,100 sq ft · Built-up 800 sq ft · Super 1,000–1,600 sq ft",
        CampaignWizardService.flatAreaText(
            Map.of(
                "areaFrom", "650", "areaTo", "1100",
                "builtFrom", "800",
                "superFrom", "1000", "superTo", "1600")));
    assertEquals("", CampaignWizardService.flatAreaText(Map.of()));
    CampaignWizardService svc =
        new CampaignWizardService(null, null, null, null, null, null, null, null);
    String text =
        String.valueOf(
            svc.buildPack(Map.of("project", "Dev State", "ptype", "Flat", "price", "45", "city", "Kharar"))
                .get("primaryText"));
    assertTrue(!text.contains("0–0") && !text.contains("sq ft"), text);
  }

  @Test
  void buildPackProducesThreeVariants() {
    CampaignWizardService svc =
        new CampaignWizardService(null, null, null, null, null, null, null, null);
    Map<String, Object> pack =
        svc.buildPack(
            Map.of(
                "project", "Flat by VRS",
                "ptype", "Flat",
                "bhk", "2 BHK",
                "status", "Under construction",
                "price", "35",
                "city", "Rajpura",
                "goal", "Site visits",
                "budget", 1000,
                "radius", 25,
                "feats", List.of("Gated society", "Bank loan approved")));
    assertEquals("Flat by VRS – Flat – Rajpura – Site Visit", pack.get("campaignName"));
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> variants = (List<Map<String, Object>>) pack.get("variants");
    assertEquals(3, variants.size());
    assertTrue(String.valueOf(pack.get("primaryText")).contains("Flat by VRS"));
    assertTrue(String.valueOf(variants.get(0).get("headline")).contains("Visit"));
  }

  @Test
  void copyMatchesTheFrontendRulesAndLengthLimits() {
    CampaignWizardService svc =
        new CampaignWizardService(null, null, null, null, null, null, null, null);
    Map<String, Object> brief = new java.util.HashMap<>();
    brief.put("project", "Green Valley Heights Residency");
    brief.put("developer", "Sunrise Builders");
    brief.put("rera", "PBRERA-SAS80-PR0123");
    brief.put("city", "Sahibzada Ajit Singh Nagar");
    brief.put("ptype", "Flat");
    brief.put("price", "45");
    brief.put("priceHigh", "90");
    brief.put("landmarks", "Airport Road, Chandigarh University");
    brief.put("feats", List.of("Gated society", "Clubhouse", "Power backup", "Park"));
    brief.put("offer", "Free modular kitchen");
    brief.put("offerEnd", "2026-12-31");
    for (String goal : List.of("Site visits", "Generate qualified leads", "Promote a project launch", "Promote a special offer")) {
      brief.put("goal", goal);
      @SuppressWarnings("unchecked")
      List<Map<String, Object>> variants = (List<Map<String, Object>>) svc.buildPack(brief).get("variants");
      assertEquals(List.of("Family", "Urgent offer", "Investment"), variants.stream().map(v -> v.get("tag")).toList());
      for (Map<String, Object> v : variants) {
        String h = String.valueOf(v.get("headline"));
        String d = String.valueOf(v.get("description"));
        assertTrue(h.length() <= CampaignWizardService.HEADLINE_MAX, h);
        assertTrue(d.length() <= CampaignWizardService.DESCRIPTION_MAX, d);
      }
      String[] lines = String.valueOf(variants.get(0).get("primaryText")).split("\n");
      assertEquals("Your family's next home: Green Valley Heights Residency. By Sunrise Builders.", lines[0]);
      assertTrue(List.of(lines).contains("📍 Near Airport Road, Chandigarh University | ✨ Gated society, Clubhouse, Power backup"));
      assertTrue(lines[lines.length - 1].startsWith("RERA: PBRERA-SAS80-PR0123 · "));
    }
    brief.put("creativeTone", "investment-focused");
    Map<String, Object> pack = svc.buildPack(brief);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> variants = (List<Map<String, Object>>) pack.get("variants");
    assertEquals(variants.get(2).get("headline"), pack.get("headline"));
    assertEquals("Premium flats near", CampaignWizardService.fitText(List.of("Premium flats near the airport road"), 20));
  }

  @Test
  void applyCopyEditsKeepsGeneratedCopyUntilTheDealerChangesIt() {
    Map<String, Object> chosen = new java.util.LinkedHashMap<>();
    chosen.put("id", "A");
    chosen.put("primaryText", "Generated caption");
    chosen.put("headline", "Generated headline");
    chosen.put("description", "Generated desc");

    Map<String, Object> untouched = CampaignWizardService.applyCopyEdits(Map.of(), chosen);
    assertEquals("Generated caption", untouched.get("primaryText"));

    Map<String, Object> edits = Map.of("A", Map.of("primaryText", "Edited Shimla caption", "headline", "Visit Shimla"));
    Map<String, Object> edited = CampaignWizardService.applyCopyEdits(Map.of("copyEdits", edits), chosen);
    assertEquals("Edited Shimla caption", edited.get("primaryText"));
    assertEquals("Visit Shimla", edited.get("headline"));
    assertEquals("Generated desc", edited.get("description"));
  }

  @Test
  void himachalCirclesCountAsMappedAreas() {
    String json =
        """
        {"type":"FeatureCollection","features":[
          {"type":"Feature","properties":{"regionType":"radius","name":"Shimla"}},
          {"type":"Feature","properties":{"regionType":"radius","name":"Solan"}},
          {"type":"Feature","properties":{"regionType":"radius","name":"Dharamshala"}},
          {"type":"Feature","properties":{"regionType":"radius","name":"Kangra"}}
        ]}
        """;
    assertEquals(4, CampaignWizardService.audienceFeatureCount(json));
    assertEquals(0, CampaignWizardService.audienceFeatureCount("{}"));
    assertEquals(
        2,
        CampaignWizardService.customLocationCount(
            Map.of("geoLocations", Map.of("custom_locations", List.of(Map.of(), Map.of())))));
  }
}
