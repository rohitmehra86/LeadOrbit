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
  void buildPackProducesThreeVariants() {
    CampaignWizardService svc =
        new CampaignWizardService(null, null, null, null, null, null, null);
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
    assertTrue(String.valueOf(variants.get(0).get("headline")).contains("Site Visit"));
  }
}
