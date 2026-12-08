package com.leadorbit.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
      "leadorbit.token-encryption-key=test-token-encryption-key-32b!!"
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
