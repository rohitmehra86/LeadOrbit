package com.leadorbit.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.meta.MetaDemoSupport;
import com.leadorbit.security.TokenCrypto;
import com.leadorbit.store.MetaConnectionStore;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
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

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(
    properties = {
      "leadorbit.api-auth-required=true",
      "leadorbit.meta.demo-mode=true",
      "leadorbit.meta.app-id=",
      "leadorbit.meta.app-secret=",
      "spring.datasource.url=jdbc:h2:mem:lo_meta_oauth;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH"
    })
class MetaOAuthSecurityTest {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;
  @Autowired MetaConnectionStore connections;
  @Autowired TokenCrypto crypto;
  @Autowired JdbcTemplate jdbc;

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
                        {"email":"meta-owner-%d@example.com","password":"password12","fullName":"Meta Owner","organizationName":"Meta Org %d"}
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
  void oauthStartDemoCreatesBoundPending() throws Exception {
    MvcResult res =
        mvc.perform(
                post("/api/v1/orgs/" + orgId + "/meta/oauth/start")
                    .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("demo"))
            .andExpect(jsonPath("$.nonce").isString())
            .andReturn();
    String nonce = mapper.readTree(res.getResponse().getContentAsString()).path("nonce").asText();
    var pending = connections.requireValidPending(nonce, orgId);
    assertEquals(userId, pending.userId());
    assertTrue(MetaDemoSupport.isDemoToken(pending.accessToken()));
  }

  @Test
  void invalidStateCallbackRejected() throws Exception {
    mvc.perform(get("/api/v1/meta/oauth/callback").param("state", "not-a-valid-state").param("code", "x"))
        .andExpect(status().is3xxRedirection());
  }

  @Test
  void expiredPendingRejected() {
    String nonce = MetaConnectionStore.newNonce();
    connections.createPending(nonce, orgId, userId);
    jdbc.update(
        "UPDATE lo_meta_oauth_pending SET expires_at = ? WHERE nonce = ?",
        java.sql.Timestamp.from(Instant.now().minusSeconds(60)),
        nonce);
    assertThrows(
        IllegalArgumentException.class, () -> connections.requireValidPending(nonce, orgId));
  }

  @Test
  void replayedPendingRejected() {
    String nonce = MetaConnectionStore.newNonce();
    connections.createPendingWithToken(nonce, orgId, userId, MetaDemoSupport.DEMO_TOKEN, "demo");
    connections.markPendingConsumed(nonce, orgId);
    assertThrows(
        IllegalArgumentException.class, () -> connections.requireValidPending(nonce, orgId));
  }

  @Test
  void crossOrgPendingRejected() {
    String nonce = MetaConnectionStore.newNonce();
    connections.createPendingWithToken(nonce, orgId, userId, MetaDemoSupport.DEMO_TOKEN, "demo");
    assertThrows(
        IllegalArgumentException.class,
        () -> connections.requireValidPending(nonce, "other-org-id"));
  }

  @Test
  void attachTokenPreservesInitiatingUser() {
    String nonce = MetaConnectionStore.newNonce();
    connections.createPending(nonce, orgId, userId);
    connections.attachTokenToPending(
        nonce, orgId, "EAAB-test-token", "long_lived", Instant.now().plusSeconds(3600));
    var pending = connections.requireValidPending(nonce, orgId);
    assertEquals(userId, pending.userId());
    assertEquals("EAAB-test-token", pending.accessToken());
    assertEquals("long_lived", pending.tokenKind());
  }

  @Test
  void completeRequiresReplaceExistingWhenConnected() throws Exception {
    String nonce = MetaConnectionStore.newNonce();
    connections.createPendingWithToken(nonce, orgId, userId, MetaDemoSupport.DEMO_TOKEN, "demo");
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/meta/oauth/complete")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    mapper.writeValueAsString(
                        Map.of(
                            "nonce",
                            nonce,
                            "adAccountId",
                            MetaDemoSupport.AD_ACCOUNT_ID,
                            "pageId",
                            MetaDemoSupport.PAGE_ID,
                            "pixelId",
                            MetaDemoSupport.PIXEL_ID))))
        .andExpect(status().isOk());

    String nonce2 = MetaConnectionStore.newNonce();
    connections.createPendingWithToken(nonce2, orgId, userId, MetaDemoSupport.DEMO_TOKEN, "demo");
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/meta/oauth/complete")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    mapper.writeValueAsString(
                        Map.of(
                            "nonce",
                            nonce2,
                            "adAccountId",
                            MetaDemoSupport.AD_ACCOUNT_ID,
                            "pageId",
                            MetaDemoSupport.PAGE_ID))))
        .andExpect(status().is4xxClientError());

    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/meta/oauth/complete")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    mapper.writeValueAsString(
                        Map.of(
                            "nonce",
                            nonce2,
                            "adAccountId",
                            MetaDemoSupport.AD_ACCOUNT_ID,
                            "pageId",
                            MetaDemoSupport.PAGE_ID,
                            "replaceExisting",
                            "true"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.item.connected").value(true));
  }

  @Test
  void completeAutoReplacesWhenTokenUnreadable() throws Exception {
    // Seed a row encrypted with a foreign key so current TokenCrypto cannot read it.
    TokenCrypto other = new TokenCrypto("foreign-encryption-key-material-zzz", "fallback");
    String sealed = other.encrypt("EAAB-stale");
    jdbc.update("DELETE FROM lo_meta_connections WHERE org_id = ?", orgId);
    jdbc.update(
        """
        INSERT INTO lo_meta_connections
          (org_id, access_token, ad_account_id, page_id, token_kind, updated_at)
        VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
        """,
        orgId,
        sealed,
        "act_old",
        "page_old",
        "long_lived");
    assertTrue(connections.toPublic(orgId).tokenUnreadable());

    String nonce = MetaConnectionStore.newNonce();
    connections.createPendingWithToken(nonce, orgId, userId, MetaDemoSupport.DEMO_TOKEN, "demo");
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/meta/oauth/complete")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    mapper.writeValueAsString(
                        Map.of(
                            "nonce",
                            nonce,
                            "adAccountId",
                            MetaDemoSupport.AD_ACCOUNT_ID,
                            "pageId",
                            MetaDemoSupport.PAGE_ID,
                            "pixelId",
                            MetaDemoSupport.PIXEL_ID,
                            "replaceExisting",
                            false))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.item.connected").value(true))
        .andExpect(jsonPath("$.item.tokenUnreadable").value(false));
  }

  @Test
  void oauthAssetsAllowedWithValidNonceWithoutJwt() throws Exception {
    String nonce = MetaConnectionStore.newNonce();
    connections.createPendingWithToken(nonce, orgId, userId, MetaDemoSupport.DEMO_TOKEN, "demo");
    mvc.perform(get("/api/v1/orgs/" + orgId + "/meta/oauth/assets").param("nonce", nonce))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.adAccounts").isArray())
        .andExpect(jsonPath("$.pages").isArray());
  }

  @Test
  void oauthAssetsWithoutNonceStillRequiresAuth() throws Exception {
    mvc.perform(get("/api/v1/orgs/" + orgId + "/meta/oauth/assets"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void disconnectClearsConnection() throws Exception {
    String nonce = MetaConnectionStore.newNonce();
    connections.createPendingWithToken(nonce, orgId, userId, MetaDemoSupport.DEMO_TOKEN, "demo");
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/meta/oauth/complete")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    mapper.writeValueAsString(
                        Map.of(
                            "nonce",
                            nonce,
                            "adAccountId",
                            MetaDemoSupport.AD_ACCOUNT_ID,
                            "pageId",
                            MetaDemoSupport.PAGE_ID,
                            "pixelId",
                            MetaDemoSupport.PIXEL_ID))))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/meta/oauth/disconnect")
                .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    assertFalse(connections.hasConnection(orgId));
  }

  @Test
  void tokensEncryptedAtRest() {
    String nonce = MetaConnectionStore.newNonce();
    connections.createPendingWithToken(nonce, orgId, userId, MetaDemoSupport.DEMO_TOKEN, "demo");
    String stored =
        jdbc.queryForObject(
            "SELECT access_token FROM lo_meta_oauth_pending WHERE nonce = ?", String.class, nonce);
    assertTrue(stored.startsWith(TokenCrypto.PREFIX));
    assertFalse(stored.contains("demo:v1:"));
  }
}
