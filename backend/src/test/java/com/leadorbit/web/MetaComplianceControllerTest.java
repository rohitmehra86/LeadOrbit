package com.leadorbit.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.meta.MetaDemoSupport;
import com.leadorbit.meta.MetaSignedRequest;
import com.leadorbit.store.MetaConnectionStore;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(
    properties = {
      "leadorbit.api-auth-required=true",
      "leadorbit.meta.demo-mode=true",
      "leadorbit.meta.app-id=123456789012345",
      "leadorbit.meta.app-secret=compliance-test-secret",
      "leadorbit.meta.login-config-id=111111111111111",
      "spring.datasource.url=jdbc:h2:mem:lo_meta_compliance;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH"
    })
class MetaComplianceControllerTest {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;
  @Autowired MetaConnectionStore connections;

  String token;
  String orgId;
  String userId;

  @BeforeEach
  void register() throws Exception {
    MvcResult res =
        mvc.perform(
                post("/api/v1/auth/register")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"email":"compliance-%d@example.com","password":"password12","fullName":"Comp User","organizationName":"Comp Org %d"}
                        """
                            .formatted(System.nanoTime(), System.nanoTime())))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode body = mapper.readTree(res.getResponse().getContentAsString());
    token = body.path("token").asText();
    orgId = body.path("organizations").path(0).path("orgId").asText();
    userId = body.path("user").path("id").asText();
  }

  @Test
  void deauthorizeRemovesOnlyMatchingMetaUserConnections() throws Exception {
    seedConnection("fb_user_a");
    String otherOrg = seedSecondOrgConnection("fb_user_b");

    String signed =
        MetaSignedRequest.signForTest(
            "compliance-test-secret",
            "{\"algorithm\":\"HMAC-SHA256\",\"user_id\":\"fb_user_a\"}");

    mvc.perform(
            post("/api/v1/meta/facebook/deauthorize")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("signed_request", signed))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.ok").value(true))
        .andExpect(jsonPath("$.connectionsRemoved").value(1));

    assertFalse(connections.hasConnection(orgId));
    // other meta user connection remains
    org.junit.jupiter.api.Assertions.assertTrue(connections.hasConnection(otherOrg));
  }

  @Test
  void dataDeletionIsIdempotentAndReturnsStatusUrl() throws Exception {
    seedConnection("fb_del_1");
    String signed =
        MetaSignedRequest.signForTest(
            "compliance-test-secret",
            "{\"algorithm\":\"HMAC-SHA256\",\"user_id\":\"fb_del_1\"}");

    MvcResult first =
        mvc.perform(
                post("/api/v1/meta/facebook/data-deletion")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .param("signed_request", signed))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.confirmation_code").isString())
            .andExpect(jsonPath("$.url").isString())
            .andReturn();
    String code1 =
        mapper.readTree(first.getResponse().getContentAsString()).path("confirmation_code").asText();

    MvcResult second =
        mvc.perform(
                post("/api/v1/meta/facebook/data-deletion")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .param("signed_request", signed))
            .andExpect(status().isOk())
            .andReturn();
    String code2 =
        mapper
            .readTree(second.getResponse().getContentAsString())
            .path("confirmation_code")
            .asText();
    assertEquals(code1, code2);

    mvc.perform(get("/api/v1/meta/facebook/data-deletion/status/" + code1))
        .andExpect(status().isOk());
  }

  @Test
  void dataDeletionGetServesInstructionsHtml() throws Exception {
    mvc.perform(get("/api/v1/meta/facebook/data-deletion").accept(MediaType.TEXT_HTML))
        .andExpect(status().isOk())
        .andExpect(
            result ->
                org.junit.jupiter.api.Assertions.assertTrue(
                    result.getResponse().getContentAsString().contains("Meta / Facebook data deletion")));
  }

  @Test
  void deauthorizeGetServesInstructionsHtml() throws Exception {
    mvc.perform(get("/api/v1/meta/facebook/deauthorize").accept(MediaType.TEXT_HTML))
        .andExpect(status().isOk())
        .andExpect(
            result ->
                org.junit.jupiter.api.Assertions.assertTrue(
                    result.getResponse().getContentAsString().contains("deauthorize callback")));
  }

  @Test
  void invalidSignedRequestRejected() throws Exception {
    mvc.perform(
            post("/api/v1/meta/facebook/deauthorize")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("signed_request", "not.valid"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void oauthCallbackPathUnchanged() throws Exception {
    mvc.perform(get("/api/v1/meta/oauth/callback").param("state", "bad").param("code", "x"))
        .andExpect(status().is3xxRedirection());
  }

  private void seedConnection(String metaUserId) {
    connections.upsert(
        new MetaConnectionStore.Connection(
            orgId,
            MetaDemoSupport.DEMO_TOKEN,
            MetaDemoSupport.AD_ACCOUNT_ID,
            MetaDemoSupport.PAGE_ID,
            MetaDemoSupport.PIXEL_ID,
            MetaDemoSupport.LEAD_FORM_ID,
            Instant.now().plusSeconds(3600),
            null,
            null,
            null,
            null,
            userId,
            "demo",
            null,
            "seed",
            metaUserId,
            "Seed Meta User"));
  }

  private String seedSecondOrgConnection(String metaUserId) throws Exception {
    MvcResult res =
        mvc.perform(
                post("/api/v1/auth/register")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"email":"other-%d@example.com","password":"password12","fullName":"Other","organizationName":"Other Org %d"}
                        """
                            .formatted(System.nanoTime(), System.nanoTime())))
            .andExpect(status().isOk())
            .andReturn();
    String otherOrg =
        mapper
            .readTree(res.getResponse().getContentAsString())
            .path("organizations")
            .path(0)
            .path("orgId")
            .asText();
    String otherUser =
        mapper.readTree(res.getResponse().getContentAsString()).path("user").path("id").asText();
    connections.upsert(
        new MetaConnectionStore.Connection(
            otherOrg,
            MetaDemoSupport.DEMO_TOKEN,
            MetaDemoSupport.AD_ACCOUNT_ID,
            MetaDemoSupport.PAGE_ID,
            null,
            null,
            Instant.now().plusSeconds(3600),
            null,
            null,
            null,
            null,
            otherUser,
            "demo",
            null,
            "seed-b",
            metaUserId,
            "Other Meta User"));
    return otherOrg;
  }
}
