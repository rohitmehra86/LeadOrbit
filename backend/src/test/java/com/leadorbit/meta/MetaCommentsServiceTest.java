package com.leadorbit.meta;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MetaCommentsServiceTest {

  private static final ObjectMapper JSON = new ObjectMapper();

  @Test
  void readsCommentsAndMarksThoseThePageAnswered() throws Exception {
    JsonNode post =
        JSON.readTree(
            """
            {"permalink_url":"https://facebook.com/p/1","comments":{"data":[
              {"id":"555_1","message":"Price kitna hai?","created_time":"2026-12-20T10:00:00+0000",
               "from":{"id":"u1","name":"Rohit"},"comment_count":1,
               "comments":{"data":[{"from":{"id":"PAGE"}}]}},
              {"id":"555_2","message":"Location?","created_time":"2026-12-20T11:00:00+0000",
               "from":{"id":"u2","name":"Simran"},"comment_count":0},
              {"id":"555_3","message":"Thanks all!","from":{"id":"PAGE","name":"Raj"}}
            ]}}
            """);
    List<Map<String, Object>> items =
        MetaCommentsService.comments("PAGE_555", post, "PAGE", "c1", "VRS Greens");
    assertThat(items).hasSize(2);
    assertThat(items.get(0))
        .containsEntry("replied", true)
        .containsEntry("fromName", "Rohit")
        .containsEntry("campaignName", "VRS Greens")
        .containsEntry("permalink", "https://facebook.com/p/1")
        .containsEntry("createdTime", "2026-12-20T10:00:00Z");
    assertThat(items.get(1)).containsEntry("replied", false).containsEntry("message", "Location?");
  }

  @Test
  void onlyAcceptsCommentsOnTheGivenPost() {
    assertThat(MetaCommentsService.belongsToPost("555_9", "123_555")).isTrue();
    assertThat(MetaCommentsService.belongsToPost("556_9", "123_555")).isFalse();
    assertThat(MetaCommentsService.belongsToPost("555_9/../me", "123_555")).isFalse();
    assertThat(MetaCommentsService.belongsToPost(null, "123_555")).isFalse();
  }

  @Test
  void spotsPermissionErrors() {
    assertThat(MetaCommentsService.isPermissionError("meta 1/comments: (#200) x (code=200)")).isTrue();
    assertThat(MetaCommentsService.isPermissionError("meta 1/comments: no (code=10 subcode=1)")).isTrue();
    assertThat(MetaCommentsService.isPermissionError("meta 1/comments: bad param (code=100)")).isFalse();
  }
}
