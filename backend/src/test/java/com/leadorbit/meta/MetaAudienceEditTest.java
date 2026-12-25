package com.leadorbit.meta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MetaAudienceEditTest {

  private final ObjectMapper mapper = new ObjectMapper();

  private ObjectNode targeting(String json) throws Exception {
    return (ObjectNode) mapper.readTree(json);
  }

  @Test
  void newAreasReplaceOldOnesAndKeepPlacements() throws Exception {
    ObjectNode t =
        targeting(
            """
            {"geo_locations":{"custom_locations":[{"latitude":1,"longitude":2,"radius":5,"distance_unit":"mile"}],
             "location_types":["home"]},
             "publisher_platforms":["facebook","instagram"],"age_min":18,"age_max":65}
            """);
    var edit =
        MetaCampaignEditService.parseEdit(
            Map.of(
                "locations",
                List.of(
                    Map.of("latitude", 30.7046, "longitude", 76.7179, "radius", 12),
                    Map.of("latitude", "30.9", "longitude", "75.85", "radius", "25.55"))));
    JsonNode out = MetaCampaignEditService.applyTargeting(t, edit, "IN");
    JsonNode locs = out.path("geo_locations").path("custom_locations");
    assertThat(locs).hasSize(2);
    assertThat(locs.get(0).path("radius").asDouble()).isEqualTo(12.0);
    assertThat(locs.get(1).path("radius").asDouble()).isEqualTo(25.6);
    assertThat(locs.get(1).path("distance_unit").asText()).isEqualTo("kilometer");
    assertThat(out.path("geo_locations").has("countries")).isFalse();
    assertThat(out.path("geo_locations").path("location_types").get(0).asText()).isEqualTo("home");
    assertThat(out.path("publisher_platforms").toString()).isEqualTo("[\"facebook\",\"instagram\"]");
  }

  @Test
  void noAreasMeansWholeCountry() throws Exception {
    ObjectNode t = targeting("{\"geo_locations\":{\"custom_locations\":[{\"latitude\":1,\"longitude\":2,\"radius\":5}]}}");
    var edit = MetaCampaignEditService.parseEdit(Map.of("locations", List.of()));
    JsonNode out = MetaCampaignEditService.applyTargeting(t, edit, "IN");
    assertThat(out.path("geo_locations").has("custom_locations")).isFalse();
    assertThat(out.path("geo_locations").path("countries").get(0).asText()).isEqualTo("IN");
  }

  @Test
  void ageIsAppliedAndOtherFieldsLeftAlone() throws Exception {
    ObjectNode t = targeting("{\"geo_locations\":{\"countries\":[\"IN\"]},\"age_min\":18,\"age_max\":65}");
    var edit = MetaCampaignEditService.parseEdit(Map.of("ageMin", 25, "ageMax", "45"));
    JsonNode out = MetaCampaignEditService.applyTargeting(t, edit, "IN");
    assertThat(out.path("age_min").asInt()).isEqualTo(25);
    assertThat(out.path("age_max").asInt()).isEqualTo(45);
    assertThat(out.path("geo_locations").path("countries").get(0).asText()).isEqualTo("IN");
  }

  @Test
  void readAudienceConvertsMilesAndLocksAgeForHousing() throws Exception {
    JsonNode t =
        targeting(
            "{\"geo_locations\":{\"custom_locations\":[{\"latitude\":30.7,\"longitude\":76.7,\"radius\":10,\"distance_unit\":\"mile\"}]}}");
    Map<String, Object> a = MetaCampaignEditService.readAudience(t, true);
    @SuppressWarnings("unchecked")
    var locs = (List<Map<String, Object>>) a.get("locations");
    assertThat(locs.get(0).get("radius")).isEqualTo(16.1);
    assertThat(a.get("ageMin")).isEqualTo(18);
    assertThat(a.get("ageMax")).isEqualTo(65);
    assertThat(a.get("ageLocked")).isEqualTo(true);
    assertThat(MetaCampaignEditService.readAudience(t, false).get("ageLocked")).isEqualTo(false);
    JsonNode custom =
        targeting("{\"geo_locations\":{\"countries\":[\"IN\"]},\"age_min\":35,\"age_max\":65}");
    assertThat(MetaCampaignEditService.readAudience(custom, true).get("ageMin")).isEqualTo(35);
    assertThat(MetaCampaignEditService.readAudience(custom, true).get("ageLocked")).isEqualTo(false);
  }

  @Test
  void narrowedAgeEditExcludesUnknownWhatsAppAge() throws Exception {
    ObjectNode t = targeting("{\"geo_locations\":{\"countries\":[\"IN\"]},\"age_min\":18,\"age_max\":65}");
    var edit = MetaCampaignEditService.parseEdit(Map.of("ageMin", 35, "ageMax", 65));
    ObjectNode out = MetaCampaignEditService.applyTargeting(t, edit, "IN");
    assertThat(out.path("age_min").asInt()).isEqualTo(35);
    assertThat(out.path("user_age_unknown").asBoolean()).isFalse();
    assertThat(out.path("targeting_automation").path("advantage_audience").asInt(-1)).isZero();
  }

  @Test
  void housingDetectedFromCampaign() throws Exception {
    assertThat(MetaCampaignEditService.isHousing(mapper.readTree("{\"special_ad_categories\":[\"HOUSING\"]}"))).isTrue();
    assertThat(MetaCampaignEditService.isHousing(mapper.readTree("{\"special_ad_categories\":[]}"))).isFalse();
  }

  @Test
  void validatesAreasAgeAndStart() {
    assertThatThrownBy(
            () -> MetaCampaignEditService.parseEdit(
                Map.of("locations", List.of(Map.of("latitude", 30, "longitude", 76, "radius", 0.5)))))
        .hasMessageContaining("Radius");
    assertThatThrownBy(
            () -> MetaCampaignEditService.parseEdit(
                Map.of("locations", List.of(Map.of("latitude", 95, "longitude", 76, "radius", 5)))))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> MetaCampaignEditService.parseEdit(Map.of("ageMin", 16)))
        .hasMessageContaining("between 18 and 65");
    assertThatThrownBy(() -> MetaCampaignEditService.parseEdit(Map.of("ageMin", 40, "ageMax", 30)))
        .hasMessageContaining("above maximum");
    assertThatThrownBy(
            () -> MetaCampaignEditService.parseEdit(Map.of("startTime", Instant.now().plusSeconds(60).toString())))
        .hasMessageContaining("10 minutes");
    String start = Instant.now().plusSeconds(86400 * 2).toString();
    String end = Instant.now().plusSeconds(86400).toString();
    assertThatThrownBy(() -> MetaCampaignEditService.parseEdit(Map.of("startTime", start, "endTime", end)))
        .hasMessageContaining("after the start");

    var ok = MetaCampaignEditService.parseEdit(Map.of("startTime", start));
    assertThat(ok.touchesSpend()).isTrue();
    assertThat(MetaCampaignEditService.parseEdit(Map.of("ageMin", 25)).touchesSpend()).isFalse();
  }

  @Test
  void startIsEditableOnlyBeforeItBegins() {
    assertThat(MetaCampaignEditService.startEditable(null)).isTrue();
    assertThat(MetaCampaignEditService.startEditable(Instant.now().plusSeconds(3600).toString())).isTrue();
    assertThat(MetaCampaignEditService.startEditable("2024-01-01T10:00:00+0530")).isFalse();
    // Meta's own format (offset without colon) for a future start must stay editable.
    String future = java.time.OffsetDateTime.now(java.time.ZoneOffset.ofHoursMinutes(5, 30)).plusDays(3)
        .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXX"));
    assertThat(future).endsWith("+0530");
    assertThat(MetaCampaignEditService.startEditable(future)).isTrue();
    assertThat(MetaCampaignEditService.parseInstant("2026-12-20T10:00:00+0530").toString())
        .isEqualTo("2026-12-20T04:30:00Z");
  }
}
