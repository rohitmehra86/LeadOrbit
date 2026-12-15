package com.leadorbit.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * The local profile builds its H2 schema from schema.sql (Supabase migrations never run there).
 * Guards against Studio / AI tables missing locally ("bad SQL grammar" on the Studio page).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:lo_studio_schema_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
      "leadorbit.api-auth-required=true",
      "leadorbit.token-encryption-key=test-token-encryption-key-32b!!"
    })
class CreativeStudioLocalSchemaTest {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;

  @Test
  void studioAssetsVersionsAndAiUsageWorkOnLocalSchema() throws Exception {
    String email = "studio-" + System.nanoTime() + "@example.com";
    JsonNode reg =
        json(
            mvc.perform(
                    post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            """
                            {"email":"%s","password":"password123","fullName":"Owner","organizationName":"Studio Org"}
                            """
                                .formatted(email)))
                .andExpect(status().isOk()));
    String auth = "Bearer " + reg.path("token").asText();
    String org = reg.path("organizations").path(0).path("orgId").asText();
    String base = "/api/v1/orgs/" + org + "/creative-studio";

    // The exact call that failed on the Studio page.
    JsonNode empty = json(mvc.perform(get(base + "/assets").header("Authorization", auth)).andExpect(status().isOk()));
    assertThat(empty.path("items")).isEmpty();

    JsonNode asset =
        json(
            mvc.perform(
                    post(base + "/assets")
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Sunrise ad\",\"headline\":\"2 BHK\",\"primaryText\":\"Book a visit\"}"))
                .andExpect(status().isOk()));
    String id = asset.path("id").asText();
    assertThat(id).isNotBlank();

    mvc.perform(
            post(base + "/assets/" + id + "/versions")
                .header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"headline\":\"3 BHK\",\"primaryText\":\"Now booking\"}"))
        .andExpect(status().isOk());
    JsonNode versions =
        json(mvc.perform(get(base + "/assets/" + id + "/versions").header("Authorization", auth)).andExpect(status().isOk()));
    assertThat(versions.path("items").size()).isGreaterThanOrEqualTo(1);
    mvc.perform(post(base + "/assets/" + id + "/approve").header("Authorization", auth)).andExpect(status().isOk());

    JsonNode listed = json(mvc.perform(get(base + "/assets").header("Authorization", auth)).andExpect(status().isOk()));
    assertThat(listed.path("items")).hasSize(1);
    mvc.perform(get(base + "/images/jobs").header("Authorization", auth)).andExpect(status().isOk());

    JsonNode overview =
        json(mvc.perform(get(base + "/overview").header("Authorization", auth)).andExpect(status().isOk()));
    assertThat(overview.path("providers").path("geminiVideoConfigured").isBoolean()).isTrue();
    assertThat(overview.path("providers").path("heygenConfigured").isBoolean()).isTrue();
    assertThat(overview.path("providers").path("ffmpegConfigured").isBoolean()).isTrue();
    assertThat(overview.path("recentAssets").isArray()).isTrue();

    JsonNode creators =
        json(mvc.perform(get(base + "/creators").header("Authorization", auth)).andExpect(status().isOk()));
    assertThat(creators.path("items").isArray()).isTrue();

    JsonNode createdCreator =
        json(
            mvc.perform(
                    post(base + "/creators")
                        .header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            """
                            {"displayName":"Priya","consentAccepted":true,"language":"en",
                             "consentText":"I own this likeness"}
                            """))
                .andExpect(status().isOk()));
    assertThat(createdCreator.path("creator").path("id").asText()).isNotBlank();
    assertThat(createdCreator.path("creator").path("status").asText()).isNotBlank();

    mvc.perform(
            post(base + "/videos/jobs")
                .header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"script\":\"Tour this 2BHK in Pune\",\"durationSec\":15}"))
        .andExpect(status().is4xxClientError());

    String ai = "/api/v1/orgs/" + org + "/ai";
    mvc.perform(get(ai + "/usage").header("Authorization", auth)).andExpect(status().isOk());
    mvc.perform(get(ai + "/models").header("Authorization", auth)).andExpect(status().isOk());
  }

  private JsonNode json(ResultActions r) throws Exception {
    return mapper.readTree(r.andReturn().getResponse().getContentAsString());
  }
}
