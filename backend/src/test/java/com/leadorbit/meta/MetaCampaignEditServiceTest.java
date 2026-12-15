package com.leadorbit.meta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MetaCampaignEditServiceTest {

  private final ObjectMapper mapper = new ObjectMapper();

  private static MetaCampaignEditService.Edit copyEdit(
      String primary, String headline, String description, String cta, String link) {
    return new MetaCampaignEditService.Edit(
        null, null, null, primary, headline, description, cta, link, null, null, null, null);
  }

  @Test
  void imageAdCopyIsRewrittenKeepingPhotoPageAndInstagram() throws Exception {
    ObjectNode spec =
        (ObjectNode)
            mapper.readTree(
                """
                {"page_id":"1","instagram_user_id":"17","link_data":{"link":"https://old.test",
                 "message":"old","name":"Old head","description":"old d","image_hash":"abc",
                 "picture":"https://cdn/x.jpg",
                 "call_to_action":{"type":"SIGN_UP","value":{"link":"https://old.test"}}}}
                """);
    JsonNode out =
        MetaCampaignEditService.applyCopy(
            spec, copyEdit("New text", "New head", "", "LEARN_MORE", "https://new.test"));
    JsonNode ld = out.path("link_data");
    assertThat(out.path("page_id").asText()).isEqualTo("1");
    assertThat(out.path("instagram_user_id").asText()).isEqualTo("17");
    assertThat(ld.path("message").asText()).isEqualTo("New text");
    assertThat(ld.path("name").asText()).isEqualTo("New head");
    assertThat(ld.has("description")).isFalse();
    assertThat(ld.path("link").asText()).isEqualTo("https://new.test");
    assertThat(ld.path("image_hash").asText()).isEqualTo("abc");
    assertThat(ld.has("picture")).isFalse();
    assertThat(ld.path("call_to_action").path("type").asText()).isEqualTo("LEARN_MORE");
    assertThat(ld.path("call_to_action").path("value").path("link").asText()).isEqualTo("https://new.test");
  }

  @Test
  void videoAdUsesTitleAndLinkDescriptionAndLegacyInstagramFieldIsRenamed() throws Exception {
    ObjectNode spec =
        (ObjectNode)
            mapper.readTree(
                """
                {"page_id":"1","instagram_actor_id":"17","video_data":{"video_id":"v1",
                 "message":"m","title":"t","image_hash":"h","image_url":"https://cdn/t.jpg",
                 "call_to_action":{"type":"SIGN_UP","value":{"link":"https://l.test"}}}}
                """);
    JsonNode out =
        MetaCampaignEditService.applyCopy(spec, copyEdit(null, "Fresh title", "Short", null, null));
    JsonNode vd = out.path("video_data");
    assertThat(out.has("instagram_actor_id")).isFalse();
    assertThat(out.path("instagram_user_id").asText()).isEqualTo("17");
    assertThat(vd.path("title").asText()).isEqualTo("Fresh title");
    assertThat(vd.path("link_description").asText()).isEqualTo("Short");
    assertThat(vd.path("message").asText()).isEqualTo("m");
    assertThat(vd.path("video_id").asText()).isEqualTo("v1");
    assertThat(vd.has("image_url")).isFalse();
    assertThat(vd.path("call_to_action").path("value").path("link").asText()).isEqualTo("https://l.test");
  }

  @Test
  void readCopyFallsBackToSavedPlan() throws Exception {
    JsonNode spec = mapper.readTree("{\"link_data\":{\"link\":\"https://a.test\",\"message\":\"Hi\"}}");
    Map<String, Object> copy =
        MetaCampaignEditService.readCopy(spec, Map.of("headline", "Saved head"));
    assertThat(copy.get("primaryText")).isEqualTo("Hi");
    assertThat(copy.get("headline")).isEqualTo("Saved head");
    assertThat(copy.get("landingPageUrl")).isEqualTo("https://a.test");
    assertThat(copy.get("kind")).isEqualTo("image");
  }

  @Test
  void parseEditValidatesLimits() {
    Map<String, Object> ok = new HashMap<>();
    ok.put("name", " Spring launch ");
    ok.put("budgetAmount", "750");
    ok.put("headline", "x".repeat(40));
    ok.put("callToAction", "learn more");
    ok.put("endTime", Instant.now().plusSeconds(86400 * 3).toString());
    MetaCampaignEditService.Edit e = MetaCampaignEditService.parseEdit(ok);
    assertThat(e.name()).isEqualTo("Spring launch");
    assertThat(e.budgetAmount()).isEqualTo(750.0);
    assertThat(e.callToAction()).isEqualTo("LEARN_MORE");
    assertThat(e.primaryText()).isNull();

    assertThatThrownBy(() -> MetaCampaignEditService.parseEdit(Map.of("headline", "x".repeat(41))))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> MetaCampaignEditService.parseEdit(Map.of("description", "x".repeat(31))))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> MetaCampaignEditService.parseEdit(Map.of("budgetAmount", "0")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> MetaCampaignEditService.parseEdit(Map.of("landingPageUrl", "ftp://x")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> MetaCampaignEditService.parseEdit(Map.of("endTime", Instant.now().minusSeconds(60).toString())))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void placementsReviewAndAdsManagerLink() throws Exception {
    assertThat(MetaCampaignEditService.describePlacements(mapper.readTree("{}")))
        .startsWith("Automatic");
    assertThat(
            MetaCampaignEditService.describePlacements(
                mapper.readTree("{\"publisher_platforms\":[\"facebook\",\"instagram\"]}")))
        .isEqualTo("Facebook + Instagram");
    assertThat(
            MetaCampaignEditService.reviewMessages(
                mapper.readTree("{\"global\":{\"Housing\":\"Remove age targeting\"}}")))
        .containsExactly("Housing: Remove age targeting");
    assertThat(MetaCampaignEditService.adsManagerUrl("act_123", "999"))
        .isEqualTo(
            "https://adsmanager.facebook.com/adsmanager/manage/campaigns?act=123&selected_campaign_ids=999");
  }
}
