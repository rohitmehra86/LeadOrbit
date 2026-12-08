package com.leadorbit.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.store.CampaignDraftStore;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:lo_draft_lifecycle_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
      "leadorbit.api-auth-required=true",
      "leadorbit.token-encryption-key=test-token-encryption-key-32b!!",
      "leadorbit.supabase.service-role-key=",
      "leadorbit.media.local-dir=target/test-media"
    })
class CampaignDraftLifecycleTest {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;
  @Autowired CampaignDraftStore drafts;

  record Session(String token, String orgId, String userId) {}

  @Test
  void multipleDraftsListDiscardAndLaunchedDraftsAreClosed() throws Exception {
    Session s = register("drafts");
    String base = "/api/v1/orgs/" + s.orgId() + "/campaign-drafts";

    // Client-minted id (prevents duplicate drafts from racing autosaves).
    String a = UUID.randomUUID().toString();
    save(s, base, a, "Tower A launch").andExpect(status().isOk()).andExpect(jsonPath("$.id").value(a));
    // Same id again updates rather than duplicating.
    save(s, base, a, "Tower A launch v2").andExpect(status().isOk());
    // Server-minted id still supported.
    String b =
        json(save(s, base, null, "Plots phase 2").andExpect(status().isOk())).path("id").asText();
    assertThat(b).isNotBlank().isNotEqualTo(a);

    JsonNode list = json(mvc.perform(get(base).header("Authorization", bearer(s))).andExpect(status().isOk()));
    assertThat(list.path("items")).hasSize(2);
    assertThat(list.path("items").path(0).path("id").asText()).isEqualTo(b); // most recent first
    assertThat(list.path("items").path(1).path("title").asText()).isEqualTo("Tower A launch v2");
    assertThat(list.path("items").path(0).has("briefJson")).isFalse(); // summary only

    // Discard B → gone from list and latest falls back to A.
    mvc.perform(delete(base + "/" + b).header("Authorization", bearer(s)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("discarded"));
    mvc.perform(delete(base + "/" + b).header("Authorization", bearer(s))).andExpect(status().isConflict());
    save(s, base, b, "resurrect").andExpect(status().isConflict());
    mvc.perform(get(base + "/latest").header("Authorization", bearer(s)))
        .andExpect(jsonPath("$.id").value(a));

    // Launch closes the draft: it must not come back via latest/list or be saved again.
    assertThat(drafts.close(s.orgId(), s.userId(), a, CampaignDraftStore.STATUS_LAUNCHED)).isTrue();
    assertThat(drafts.close(s.orgId(), s.userId(), a, CampaignDraftStore.STATUS_DISCARDED)).isFalse();
    mvc.perform(get(base + "/latest").header("Authorization", bearer(s)))
        .andExpect(jsonPath("$.empty").value(true));
    save(s, base, a, "relaunch attempt").andExpect(status().isConflict());
    mvc.perform(delete(base + "/" + a).header("Authorization", bearer(s))).andExpect(status().isConflict());
    JsonNode after = json(mvc.perform(get(base).header("Authorization", bearer(s))));
    assertThat(after.path("items")).isEmpty();
  }

  @Test
  void listCardsCarryProjectSubtitleAndSignedThumbnail() throws Exception {
    Session s = register("drafts-thumbs");
    Session other = register("drafts-thumbs-other");
    String base = "/api/v1/orgs/" + s.orgId() + "/campaign-drafts";
    byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 'I', 'H'};
    String mine = uploadPng(s, png);
    String foreign = uploadPng(other, png);

    String withPhoto = UUID.randomUUID().toString();
    String withForeign = UUID.randomUUID().toString();
    String bare = UUID.randomUUID().toString();
    saveRaw(s, base, withPhoto, "Sunrise flats", "Sunrise Residency", creativeFor("image", mine));
    // Another org's asset id must never be signed for this org.
    saveRaw(s, base, withForeign, "Borrowed", "", creativeFor("image", foreign));
    saveRaw(s, base, bare, "No media", "", "{}");

    JsonNode items = json(mvc.perform(get(base).header("Authorization", bearer(s)))).path("items");
    assertThat(items).hasSize(3);
    JsonNode photo = byId(items, withPhoto);
    assertThat(photo.path("subtitle").asText()).isEqualTo("Sunrise Residency");
    assertThat(photo.path("mediaKind").asText()).isEqualTo("image");
    String thumb = photo.path("thumbnailUrl").asText();
    assertThat(thumb).startsWith("/api/v1/public/media/" + mine + "?exp=");
    mvc.perform(get(thumb)).andExpect(status().isOk());

    assertThat(byId(items, withForeign).path("thumbnailUrl").asText()).isEmpty();
    assertThat(byId(items, bare).path("thumbnailUrl").asText()).isEmpty();
    assertThat(byId(items, bare).path("mediaKind").asText()).isEmpty();
  }

  private JsonNode byId(JsonNode items, String id) {
    for (JsonNode n : items) {
      if (id.equals(n.path("id").asText())) return n;
    }
    throw new AssertionError("draft " + id + " not in list");
  }

  private String creativeFor(String kind, String mediaId) throws Exception {
    return mapper.writeValueAsString(
        java.util.Map.of(
            "creative",
            java.util.Map.of(
                "mode", "upload", "media", java.util.Map.of("kind", kind, "mediaId", mediaId))));
  }

  private void saveRaw(
      Session s, String base, String id, String title, String project, String creativeJson)
      throws Exception {
    String body =
        mapper.writeValueAsString(
            java.util.Map.of(
                "id", id,
                "title", title,
                "step", 5,
                "briefJson", mapper.writeValueAsString(java.util.Map.of("project", project)),
                "creativeJson", creativeJson));
    mvc.perform(
            put(base)
                .header("Authorization", bearer(s))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isOk());
  }

  private String uploadPng(Session s, byte[] png) throws Exception {
    return json(
            mvc.perform(
                    multipart("/api/v1/orgs/" + s.orgId() + "/creative-media")
                        .file(new MockMultipartFile("file", "site.png", "image/png", png))
                        .param("kind", "image")
                        .header("Authorization", bearer(s)))
                .andExpect(status().isOk()))
        .path("id")
        .asText();
  }

  @Test
  void rejectsNonUuidIdsAndOtherTenants() throws Exception {
    Session owner = register("drafts-owner");
    Session other = register("drafts-other");
    String base = "/api/v1/orgs/" + owner.orgId() + "/campaign-drafts";

    save(owner, base, "not-a-uuid", "x").andExpect(status().isBadRequest());

    String id = UUID.randomUUID().toString();
    save(owner, base, id, "Private draft").andExpect(status().isOk());

    mvc.perform(get(base).header("Authorization", bearer(other))).andExpect(status().isForbidden());
    mvc.perform(delete(base + "/" + id).header("Authorization", bearer(other)))
        .andExpect(status().isForbidden());
  }

  private ResultActions save(Session s, String base, String id, String title) throws Exception {
    String idField = id == null ? "" : "\"id\":\"" + id + "\",";
    return mvc.perform(
        put(base)
            .header("Authorization", bearer(s))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{" + idField + "\"title\":\"" + title + "\",\"step\":2,\"briefJson\":\"{}\"}"));
  }

  private Session register(String tag) throws Exception {
    String email = tag + "-" + System.nanoTime() + "@example.com";
    JsonNode body =
        json(
            mvc.perform(
                    post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            """
                            {"email":"%s","password":"password123","fullName":"Owner","organizationName":"Org %s"}
                            """
                                .formatted(email, tag)))
                .andExpect(status().isOk()));
    String token = body.path("token").asText();
    String orgId = body.path("organizations").path(0).path("orgId").asText();
    JsonNode me = json(mvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token)));
    String userId = me.path("user").path("id").asText(me.path("id").asText());
    return new Session(token, orgId, userId);
  }

  private static String bearer(Session s) {
    return "Bearer " + s.token();
  }

  private JsonNode json(ResultActions r) throws Exception {
    return mapper.readTree(r.andReturn().getResponse().getContentAsString());
  }
}
