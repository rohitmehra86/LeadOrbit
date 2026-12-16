package com.leadorbit.meta;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MetaLaunchProblemTest {

  @Test
  void overlappingLocationsBecomePlainLanguageWithAudienceFix() throws Exception {
    var err =
        new ObjectMapper()
            .readTree(
                """
                {"message":"Invalid parameter","code":100,"error_subcode":1487756,
                 "error_user_title":"Locations Overlap",
                 "error_user_msg":"Some of your locations overlap. Remove a conflicting location to continue."}
                """);
    String raw = MetaGraphClient.formatMetaError("act_2285898172251950/adsets", err);
    MetaLaunchProblem p = MetaLaunchProblem.from(new IllegalStateException(raw));
    assertThat(p.fix()).isEqualTo("audience");
    assertThat(p.getMessage())
        .contains("audience locations overlap")
        .doesNotContain("code=")
        .doesNotContain("act_");
    assertThat(p.technical()).contains("subcode=1487756").doesNotContain("act_");
  }

  @Test
  void ownValidationMessagesPassThroughWithTheRightStep() {
    assertThat(MetaLaunchProblem.from(new IllegalStateException("A lifetime budget needs an end date")).fix())
        .isEqualTo("schedule");
    MetaLaunchProblem conn =
        MetaLaunchProblem.from(
            new IllegalStateException("Connect Meta for this organization first (Integrations → Meta)"));
    assertThat(conn.fix()).isEqualTo("meta");
    assertThat(conn.technical()).isEmpty();
  }

  @Test
  void leftoverCampaignNoteIsKept() {
    MetaLaunchProblem p =
        MetaLaunchProblem.from(
            new IllegalStateException(
                "Meta act_1/ads: Something broke (code=1) — Note: an empty paused campaign may remain in Ads Manager (ID 42). You can delete it there."));
    assertThat(p.getMessage()).contains("ID 42").doesNotContain("Nothing was created");
  }

  @Test
  void countryIsNotSentAlongsideMapAreas() {
    Map<String, Object> plan =
        Map.of(
            "metaTargeting",
            Map.of(
                "geoLocations",
                Map.of(
                    "custom_locations",
                    List.of(Map.of("latitude", 30.7046, "longitude", 76.7179, "radius", 80, "distance_unit", "kilometer")))));
    String withAreas = MetaLaunchService.buildTargetingJson(plan, "IN", true);
    assertThat(withAreas).contains("custom_locations").doesNotContain("countries");
    assertThat(MetaLaunchService.buildTargetingJson(Map.of(), "IN", true)).contains("\"countries\":[\"IN\"]");
  }
  @Test
  void personalWhatsAppNumberGetsItsOwnFix() throws Exception {
    // The exact error Meta returned for a Page linked to a personal WhatsApp number.
    var err =
        new ObjectMapper()
            .readTree(
                """
                {"message":"Invalid parameter","code":100,"error_subcode":2446885,
                 "error_user_title":"Page with WhatsApp business account required",
                 "error_user_msg":"The WhatsApp number linked to your Page is a personal account. You must connect a WhatsApp Business account to drive traffic to WhatsApp."}
                """);
    String raw = MetaGraphClient.formatMetaError("act_4562578287338932/adsets", err);
    MetaLaunchProblem p = MetaLaunchProblem.from(new IllegalStateException(raw));
    assertThat(p.fix()).isEqualTo("whatsapp_business");
    assertThat(p.getMessage())
        .contains("personal WhatsApp number")
        .contains("Nothing was created")
        .doesNotContain("act_");
    assertThat(p.technical()).contains("subcode=2446885");
  }

  @Test
  void otherWhatsAppAndInstantFormErrorsPointToTheRightFix() {
    assertThat(
            MetaLaunchProblem.from(
                    new IllegalStateException("Meta act_1/adsets: No WhatsApp number linked (code=100)"))
                .fix())
        .isEqualTo("whatsapp");
    MetaLaunchProblem terms =
        MetaLaunchProblem.from(
            new IllegalStateException(
                "Meta 123/leadgen_forms: You must accept the Lead Ads Terms of Service (code=100)"));
    assertThat(terms.fix()).isEqualTo("lead_terms");
    assertThat(terms.getMessage()).startsWith("Accept Meta's Lead Ads terms");
    assertThat(
            MetaLaunchProblem.from(
                    new IllegalStateException("Meta 123/leadgen_forms: Invalid privacy policy (code=100)"))
                .fix())
        .isEqualTo("instant_form");
    // "photos" contains "tos" but is not about the terms.
    assertThat(
            MetaLaunchProblem.from(
                    new IllegalStateException("Meta 123/leadgen_forms: Too many photos (code=100)"))
                .fix())
        .isEqualTo("instant_form");
    assertThat(
            MetaLaunchProblem.from(
                    new IllegalStateException(
                        "Instant Forms need Page access. Open Integrations → Meta and reconnect, then publish again"))
                .fix())
        .isEqualTo("meta");
  }
}
