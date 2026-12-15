package com.leadorbit.meta;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MetaPlacementsTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void linkedInstagramTargetsFacebookAndInstagram() throws Exception {
    String base = MetaLaunchService.buildTargetingJson(Map.of(), "IN", true);
    JsonNode t = mapper.readTree(MetaLaunchService.withPlacements(base, "17841400000000000"));
    assertThat(t.path("publisher_platforms").toString()).isEqualTo("[\"facebook\",\"instagram\"]");
    assertThat(t.path("geo_locations").path("countries").get(0).asText()).isEqualTo("IN");
  }

  @Test
  void withoutInstagramPlacementsStayAutomatic() {
    String base = MetaLaunchService.buildTargetingJson(Map.of(), "IN", true);
    assertThat(MetaLaunchService.withPlacements(base, null)).isEqualTo(base);
    assertThat(MetaLaunchService.withPlacements(base, " ")).isEqualTo(base);
  }

  @Test
  void reelsOnlyTargetsFacebookAndInstagramReelsOnMobile() throws Exception {
    String base = MetaLaunchService.buildTargetingJson(Map.of(), "IN", true);
    JsonNode t = mapper.readTree(MetaLaunchService.withPlacements(base, "1784", true));
    assertThat(t.path("publisher_platforms").toString()).isEqualTo("[\"facebook\",\"instagram\"]");
    assertThat(t.path("facebook_positions").toString()).isEqualTo("[\"facebook_reels\"]");
    assertThat(t.path("instagram_positions").toString()).isEqualTo("[\"reels\"]");
    assertThat(t.path("device_platforms").toString()).isEqualTo("[\"mobile\"]");
    assertThat(MetaCampaignEditService.reelsOnly(t)).isTrue();
    assertThat(MetaCampaignEditService.describePlacements(t))
        .isEqualTo("Facebook + Instagram · Reels only");

    JsonNode fbOnly = mapper.readTree(MetaLaunchService.withPlacements(base, null, true));
    assertThat(fbOnly.path("publisher_platforms").toString()).isEqualTo("[\"facebook\"]");
    assertThat(fbOnly.has("instagram_positions")).isFalse();
    assertThat(MetaCampaignEditService.describePlacements(fbOnly)).isEqualTo("Facebook · Reels only");

    JsonNode all = mapper.readTree(MetaLaunchService.withPlacements(base, "1784", false));
    assertThat(MetaCampaignEditService.reelsOnly(all)).isFalse();
    assertThat(MetaCampaignEditService.describePlacements(all)).isEqualTo("Facebook + Instagram");
  }

  @Test
  void storySpecCarriesInstagramUserWhenLinked() throws Exception {
    JsonNode spec =
        mapper.readTree(
            MetaLaunchService.objectStorySpec("1234", "1784", "link_data", "{\"link\":\"https://x.test\"}"));
    assertThat(spec.path("page_id").asText()).isEqualTo("1234");
    assertThat(spec.path("instagram_user_id").asText()).isEqualTo("1784");
    assertThat(spec.path("link_data").path("link").asText()).isEqualTo("https://x.test");

    JsonNode noIg =
        mapper.readTree(MetaLaunchService.objectStorySpec("1234", null, "video_data", "{}"));
    assertThat(noIg.has("instagram_user_id")).isFalse();
    assertThat(noIg.has("video_data")).isTrue();
  }
}
