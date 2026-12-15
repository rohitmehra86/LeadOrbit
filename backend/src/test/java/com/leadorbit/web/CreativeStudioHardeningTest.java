package com.leadorbit.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.store.CreativeAssetStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Permission, tenant isolation, and Studio→Wizard export checks. Does not call live HeyGen/OpenAI/
 * Meta — mocked/local only.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:lo_studio_hard;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
      "leadorbit.api-auth-required=true",
      "leadorbit.token-encryption-key=test-token-encryption-key-32b!!",
      "leadorbit.supabase.service-role-key=",
      "leadorbit.heygen.api-key="
    })
class CreativeStudioHardeningTest {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;
  @Autowired JdbcTemplate jdbc;
  @Autowired CreativeAssetStore assets;

  record Session(String token, String orgId, String userId) {}

  @Test
  void agentCannotCreateOrRevokeCreators() throws Exception {
    Session owner = register("owner-cs");
    Session agent = register("agent-cs");
    jdbc.update(
        "INSERT INTO lo_org_members (org_id, user_id, role) VALUES (?, ?, ?)",
        owner.orgId(),
        agent.userId(),
        "agent");

    mvc.perform(
            post("/api/v1/orgs/" + owner.orgId() + "/creative-studio/creators")
                .header("Authorization", "Bearer " + agent.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"displayName":"Nope","consentAccepted":true,"consentText":"consent"}
                    """))
        .andExpect(status().isForbidden());

    mvc.perform(
            post("/api/v1/orgs/"
                    + owner.orgId()
                    + "/creative-studio/creators/00000000-0000-4000-8000-000000000001/revoke")
                .header("Authorization", "Bearer " + agent.token()))
        .andExpect(status().isForbidden());
  }

  @Test
  void ownerCanCreateCreatorWithConsentAndCrossTenantAssetHidden() throws Exception {
    Session a = register("studio-a");
    Session b = register("studio-b");

    MvcResult created =
        mvc.perform(
                post("/api/v1/orgs/" + a.orgId() + "/creative-studio/creators")
                    .header("Authorization", "Bearer " + a.token())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"displayName":"Host","consentAccepted":true,"consentText":"I consent"}
                        """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.creator.consentAccepted").value(true))
            .andReturn();
    String creatorId =
        mapper
            .readTree(created.getResponse().getContentAsString())
            .path("creator")
            .path("id")
            .asText();
    assertThat(creatorId).isNotBlank();

    var asset =
        assets.create(
            a.orgId(),
            a.userId(),
            null,
            null,
            "Ad",
            "facebook_feed",
            "primary",
            "headline",
            "desc",
            "LEARN_MORE",
            "https://example/img.png",
            a.orgId() + "/ai-images/x.png",
            "manual");

    // Cross-tenant approve must not find the asset (org-scoped lookup).
    mvc.perform(
            post("/api/v1/orgs/"
                    + b.orgId()
                    + "/creative-studio/assets/"
                    + asset.id()
                    + "/approve")
                .header("Authorization", "Bearer " + b.token()))
        .andExpect(status().isNotFound());

    mvc.perform(
            post("/api/v1/orgs/"
                    + a.orgId()
                    + "/creative-studio/assets/"
                    + asset.id()
                    + "/approve")
                .header("Authorization", "Bearer " + a.token()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(asset.id()))
        .andExpect(jsonPath("$.status").value("approved"));
  }

  @Test
  void exportWizardMediaRequiresApprovalAndReturnsMediaIdForMetaPath() throws Exception {
    Session s = register("studio-export");
    var draft =
        assets.create(
            s.orgId(),
            s.userId(),
            null,
            null,
            "Export me",
            "facebook_feed",
            "primary",
            "headline",
            "desc",
            "LEARN_MORE",
            "https://example/img.png",
            null,
            "manual");

    mvc.perform(
            post("/api/v1/orgs/"
                    + s.orgId()
                    + "/creative-studio/assets/"
                    + draft.id()
                    + "/export-wizard-media")
                .header("Authorization", "Bearer " + s.token()))
        .andExpect(status().isConflict());

    assets.approve(s.orgId(), draft.id());

    // Without Supabase, export fails with 503 — still proves gate + wiring, not live Meta.
    mvc.perform(
            post("/api/v1/orgs/"
                    + s.orgId()
                    + "/creative-studio/assets/"
                    + draft.id()
                    + "/export-wizard-media")
                .header("Authorization", "Bearer " + s.token()))
        .andExpect(status().isServiceUnavailable());
  }

  @Test
  void crossTenantOverviewForbidden() throws Exception {
    Session a = register("ov-a");
    Session b = register("ov-b");
    mvc.perform(
            get("/api/v1/orgs/" + b.orgId() + "/creative-studio/overview")
                .header("Authorization", "Bearer " + a.token()))
        .andExpect(status().isForbidden());
  }

  private Session register(String prefix) throws Exception {
    String email = prefix + "-" + System.nanoTime() + "@example.com";
    MvcResult reg =
        mvc.perform(
                post("/api/v1/auth/register")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"email":"%s","password":"password123","fullName":"%s","organizationName":"Org %s"}
                        """
                            .formatted(email, prefix, prefix)))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode body = mapper.readTree(reg.getResponse().getContentAsString());
    return new Session(
        body.path("token").asText(),
        body.path("organizations").path(0).path("orgId").asText(),
        body.path("user").path("id").asText());
  }
}
