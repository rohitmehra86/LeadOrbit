package com.leadorbit.meta;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/** Meta's Reels ad rules, enforced at publish for "Reels only" videos. */
class MetaReelsRulesTest {

  @Test
  void acceptsNineBySixteenWithinMetasOnePercentTolerance() {
    assertThat(MetaReelsRules.videoProblem(1080, 1920, 30)).isEmpty();
    assertThat(MetaReelsRules.videoProblem(1440, 2560, 60)).isEmpty();
    assertThat(MetaReelsRules.videoProblem(720, 1280, 10)).isEmpty();
    assertThat(MetaReelsRules.nineBySixteen(1088, 1920)).isTrue();
    assertThat(MetaReelsRules.nineBySixteen(1080, 2340)).isFalse();
  }

  @Test
  void rejectsWrongRatioSmallWidthAndOverlongVideos() {
    assertThat(MetaReelsRules.videoProblem(1920, 1080, 20))
        .hasValueSatisfying(m -> assertThat(m).contains("9:16").contains("1920×1080"));
    // 250 px minimum under 30 s, 500 px from 30 s.
    assertThat(MetaReelsRules.videoProblem(270, 480, 20)).isEmpty();
    assertThat(MetaReelsRules.videoProblem(270, 480, 30))
        .hasValueSatisfying(m -> assertThat(m).contains("at least 500px"));
    assertThat(MetaReelsRules.videoProblem(234, 416, 5))
        .hasValueSatisfying(m -> assertThat(m).contains("at least 250px"));
    assertThat(MetaReelsRules.videoProblem(1080, 1920, 901))
        .hasValueSatisfying(m -> assertThat(m).contains("15 minutes"));
  }

  @Test
  void readsMetasMeasuredVideoShape() throws Exception {
    ObjectMapper om = new ObjectMapper();
    var shape =
        MetaGraphClient.videoShape(
            om.readTree(
                """
                {"length":42.5,"format":[
                  {"filter":"130x130","width":130,"height":231},
                  {"filter":"720x720","width":405,"height":720},
                  {"filter":"native","width":1080,"height":1920}],"id":"9"}
                """));
    assertThat(shape).hasValueSatisfying(s -> {
      assertThat(s.width()).isEqualTo(1080);
      assertThat(s.height()).isEqualTo(1920);
      assertThat(s.lengthSec()).isEqualTo(42.5);
    });
    // No native entry → widest; nothing usable or an error → unknown (not blocked).
    assertThat(
            MetaGraphClient.videoShape(
                    om.readTree(
                        "{\"format\":[{\"width\":405,\"height\":720},{\"width\":720,\"height\":1280}]}"))
                .map(MetaGraphClient.VideoShape::width))
        .contains(720);
    assertThat(MetaGraphClient.videoShape(om.readTree("{\"length\":3}"))).isEmpty();
    assertThat(MetaGraphClient.videoShape(om.readTree("{\"error\":{\"code\":100}}"))).isEmpty();
  }
}
