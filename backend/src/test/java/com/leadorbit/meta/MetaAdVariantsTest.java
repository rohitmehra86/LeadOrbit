package com.leadorbit.meta;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class MetaAdVariantsTest {
  final ObjectMapper mapper = new ObjectMapper();

  @Test
  void readsDesignIdsFromListsOrText_limitedAndCleaned() {
    assertThat(MetaAdVariants.ids(List.of("a", "b", "c", "d"), 2, false)).containsExactly("a", "b");
    assertThat(MetaAdVariants.ids("a, ,b,a", 3, false)).containsExactly("a", "b");
    // Stories ids keep their positions so they line up with the designs.
    assertThat(MetaAdVariants.ids(Arrays.asList("s1", "", null, "s4"), 3, true)).containsExactly("s1", "", "");
    // Anything that isn't a plain id is dropped (never passed to storage).
    assertThat(MetaAdVariants.ids(List.of("../etc/passwd", "ok_1"), 3, false)).containsExactly("ok_1");
    assertThat(MetaAdVariants.ids(null, 3, false)).isEmpty();
    assertThat(MetaAdVariants.ids(42, 3, false)).isEmpty();
  }

  @Test
  void namesExtraDesigns() {
    assertThat(MetaAdVariants.suffix(0)).isEmpty();
    assertThat(MetaAdVariants.suffix(2)).isEqualTo(" - design 3");
  }

  @Test
  void storiesSpecShowsTheTallImageInStoriesAndTheFeedDesignEverywhereElse() throws Exception {
    JsonNode spec =
        mapper.readTree(
            MetaAdVariants.storiesAssetFeedSpec(
                "Flats \"ready\"\nnow", "2 & 3 BHK", "", "LEARN_MORE", "https://x.test/p/o/s", "feedH", "storyH"));
    assertThat(spec.path("ad_formats").get(0).asText()).isEqualTo("SINGLE_IMAGE");
    assertThat(spec.path("optimization_type").asText()).isEqualTo("PLACEMENT");
    assertThat(spec.path("images").get(0).path("hash").asText()).isEqualTo("feedH");
    assertThat(spec.path("images").get(1).path("hash").asText()).isEqualTo("storyH");
    assertThat(spec.path("bodies").get(0).path("text").asText()).isEqualTo("Flats \"ready\"\nnow");
    assertThat(spec.has("descriptions")).isFalse();
    assertThat(spec.path("link_urls").get(0).path("website_url").asText()).isEqualTo("https://x.test/p/o/s");
    assertThat(spec.path("call_to_action_types").get(0).asText()).isEqualTo("LEARN_MORE");

    JsonNode rules = spec.path("asset_customization_rules");
    assertThat(rules.size()).isGreaterThanOrEqualTo(2); // Meta requires at least two rules
    JsonNode story = rules.get(0);
    assertThat(story.path("image_label").path("name").asText())
        .isEqualTo(spec.path("images").get(1).path("adlabels").get(0).path("name").asText());
    assertThat(story.path("customization_spec").path("facebook_positions").get(0).asText()).isEqualTo("story");
    assertThat(story.path("customization_spec").path("instagram_positions").get(0).asText()).isEqualTo("story");
    JsonNode rest = rules.get(1);
    assertThat(rest.path("customization_spec").size()).isZero();
    assertThat(rest.path("image_label").path("name").asText())
        .isEqualTo(spec.path("images").get(0).path("adlabels").get(0).path("name").asText());
  }

  @Test
  void identitySpecCarriesPageAndInstagramOnly() throws Exception {
    JsonNode s = mapper.readTree(MetaAdVariants.identitySpec("p1", " ig1 "));
    assertThat(s.path("page_id").asText()).isEqualTo("p1");
    assertThat(s.path("instagram_user_id").asText()).isEqualTo("ig1");
    assertThat(s.size()).isEqualTo(2);
    assertThat(mapper.readTree(MetaAdVariants.identitySpec("p1", null)).size()).isEqualTo(1);
  }

  @Test
  void readsAdIdsOfAnAdSet() throws Exception {
    JsonNode adset = mapper.readTree("{\"id\":\"as1\",\"ads\":{\"data\":[{\"id\":\"a1\"},{\"id\":\"a2\"},{\"id\":\"a1\"}]}}");
    assertThat(MetaAdVariants.adIdsFrom(adset)).containsExactly("a1", "a2");
    assertThat(MetaAdVariants.adIdsFrom(null)).isEmpty();
    assertThat(MetaAdVariants.adIdsFrom(mapper.readTree("{\"id\":\"as1\"}"))).isEmpty();
  }
}
