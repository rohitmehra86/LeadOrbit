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
import com.leadorbit.security.RbacBootstrap;
import com.leadorbit.store.UserStore;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:lo_indep_sec_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
      "leadorbit.api-auth-required=true",
      "leadorbit.token-encryption-key=test-token-encryption-key-32b!!"
    })
class IndependentSecurityAuditTest {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;
  @Autowired UserStore users;
  @Autowired RbacBootstrap rbac;
  @Autowired JdbcTemplate jdbc;

  @Test
  void concurrentInviteAcceptanceIsStrictlySingleUseWithout500() throws Exception {
    JsonNode owner = register("conc-owner");
    String ownerToken = owner.path("token").asText();
    String orgId = owner.path("organizations").get(0).path("orgId").asText();
    String inviteEmail = "conc-new-" + System.nanoTime() + "@example.com";

    MvcResult invited =
        mvc.perform(
                post("/api/v1/orgs/" + orgId + "/invitations")
                    .header("Authorization", "Bearer " + ownerToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + inviteEmail + "\",\"role\":\"sales_executive\"}"))
            .andExpect(status().isOk())
            .andReturn();
    String inviteUrl =
        mapper.readTree(invited.getResponse().getContentAsString()).path("acceptUrl").asText();
    String inviteToken = inviteUrl.substring(inviteUrl.indexOf("token=") + 6);

    int threads = 4;
    CountDownLatch ready = new CountDownLatch(threads);
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    try {
      List<Future<Integer>> futures = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        Callable<Integer> task =
            () -> {
              ready.countDown();
              start.await();
              MvcResult res =
                  mvc.perform(
                          post("/api/v1/auth/invite/accept")
                              .contentType(MediaType.APPLICATION_JSON)
                              .content(
                                  "{\"token\":\""
                                      + inviteToken
                                      + "\",\"fullName\":\"Concurrent User\",\"password\":\"Password123!\"}"))
                      .andReturn();
              return res.getResponse().getStatus();
            };
        futures.add(pool.submit(task));
      }
      ready.await();
      start.countDown();
      List<Integer> statuses = new ArrayList<>();
      for (Future<Integer> f : futures) {
        statuses.add(f.get());
      }
      long okCount = statuses.stream().filter(s -> s == 200).count();
      long badReqCount = statuses.stream().filter(s -> s == 400).count();
      long serverErrCount = statuses.stream().filter(s -> s >= 500).count();
      assertThat(okCount).isEqualTo(1);
      assertThat(badReqCount).isEqualTo(threads - 1);
      assertThat(serverErrCount).isZero();
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void concurrentMfaChallengeVerifyIsSingleUseAndDeactivatedUserIsRejected() throws Exception {
    JsonNode owner = register("conc-mfa");
    String token = owner.path("token").asText();
    String email = owner.path("user").path("email").asText();
    String userId = owner.path("user").path("id").asText();

    MvcResult enrolled =
        mvc.perform(post("/api/v1/auth/mfa/enroll").header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andReturn();
    String secret = mapper.readTree(enrolled.getResponse().getContentAsString()).path("secret").asText();
    mvc.perform(
            post("/api/v1/auth/mfa/confirm")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + totp(secret) + "\"}"))
        .andExpect(status().isOk());

    MvcResult loginRes =
        mvc.perform(
                post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + email + "\",\"password\":\"password123\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mfaRequired").value(true))
            .andReturn();
    String challengeId =
        mapper.readTree(loginRes.getResponse().getContentAsString()).path("challengeId").asText();
    String validCode = totp(secret);

    int threads = 4;
    CountDownLatch ready = new CountDownLatch(threads);
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    try {
      List<Future<Integer>> futures = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        futures.add(
            pool.submit(
                () -> {
                  ready.countDown();
                  start.await();
                  return mvc.perform(
                          post("/api/v1/auth/mfa/verify")
                              .contentType(MediaType.APPLICATION_JSON)
                              .content(
                                  "{\"challengeId\":\""
                                      + challengeId
                                      + "\",\"code\":\""
                                      + validCode
                                      + "\"}"))
                      .andReturn()
                      .getResponse()
                      .getStatus();
                }));
      }
      ready.await();
      start.countDown();
      List<Integer> statuses = new ArrayList<>();
      for (Future<Integer> f : futures) statuses.add(f.get());
      assertThat(statuses.stream().filter(s -> s == 200).count()).isEqualTo(1);
      assertThat(statuses.stream().filter(s -> s == 401).count()).isEqualTo(threads - 1);
    } finally {
      pool.shutdownNow();
    }

    // Issue a fresh challenge, then deactivate the user before verifying it.
    MvcResult secondLogin =
        mvc.perform(
                post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + email + "\",\"password\":\"password123\"}"))
            .andExpect(status().isOk())
            .andReturn();
    String secondChallenge =
        mapper.readTree(secondLogin.getResponse().getContentAsString()).path("challengeId").asText();

    users.setDeactivated(userId, true);
    mvc.perform(
            post("/api/v1/auth/mfa/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"challengeId\":\""
                        + secondChallenge
                        + "\",\"code\":\""
                        + totp(secret)
                        + "\"}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void legacyOwnerWithoutMemberRolesRowCannotBeDemotedOrRemovedByAdmin() throws Exception {
    JsonNode owner = register("leg-owner");
    String ownerToken = owner.path("token").asText();
    String ownerId = owner.path("user").path("id").asText();
    String orgId = owner.path("organizations").get(0).path("orgId").asText();

    JsonNode admin = register("leg-admin");
    String adminId = admin.path("user").path("id").asText();
    String adminToken = admin.path("token").asText();
    users.addMember(orgId, adminId, "admin");
    rbac.onMemberAdded(orgId, adminId, "admin");

    // Simulate pre-RBAC legacy owner row missing lo_member_roles entry
    jdbc.update("DELETE FROM lo_member_roles WHERE org_id = ? AND user_id = ?", orgId, ownerId);

    JsonNode roles =
        mapper.readTree(
            mvc.perform(
                    get("/api/v1/orgs/" + orgId + "/roles")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
    String analystRoleId = null;
    for (JsonNode r : roles.path("items")) {
      if ("analyst".equals(r.path("code").asText())) analystRoleId = r.path("id").asText();
    }
    assertThat(analystRoleId).isNotBlank();

    // Admin must NOT demote, deactivate, or remove the legacy Owner
    mvc.perform(
            put("/api/v1/orgs/" + orgId + "/rbac/members/" + ownerId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"roleId\":\"" + analystRoleId + "\"}"))
        .andExpect(status().isForbidden());

    mvc.perform(
            put("/api/v1/orgs/" + orgId + "/rbac/members/" + ownerId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"deactivated\"}"))
        .andExpect(status().isForbidden());

    mvc.perform(
            delete("/api/v1/orgs/" + orgId + "/rbac/members/" + ownerId)
                .header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isForbidden());

    // Sole legacy Owner also cannot remove or deactivate themselves
    mvc.perform(
            delete("/api/v1/orgs/" + orgId + "/rbac/members/" + ownerId)
                .header("Authorization", "Bearer " + ownerToken))
        .andExpect(status().isBadRequest());
  }

  @Test
  void customRoleCannotBeDeletedWhileMembersAreAssigned() throws Exception {
    JsonNode owner = register("role-del");
    String ownerToken = owner.path("token").asText();
    String ownerId = owner.path("user").path("id").asText();
    String orgId = owner.path("organizations").get(0).path("orgId").asText();

    JsonNode member = register("role-member");
    String memberId = member.path("user").path("id").asText();
    users.addMember(orgId, memberId, "member");
    rbac.onMemberAdded(orgId, memberId, "analyst");

    MvcResult created =
        mvc.perform(
                post("/api/v1/orgs/" + orgId + "/roles")
                    .header("Authorization", "Bearer " + ownerToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"name\":\"Field Coordinator\",\"permissions\":[\"leads.view_assigned\",\"analytics.view\"]}"))
            .andExpect(status().isOk())
            .andReturn();
    String customRoleId = mapper.readTree(created.getResponse().getContentAsString()).path("id").asText();

    mvc.perform(
            put("/api/v1/orgs/" + orgId + "/rbac/members/" + memberId)
                .header("Authorization", "Bearer " + ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"roleId\":\"" + customRoleId + "\"}"))
        .andExpect(status().isOk());

    // Deleting while assigned must return 409 Conflict
    mvc.perform(
            delete("/api/v1/orgs/" + orgId + "/roles/" + customRoleId)
                .header("Authorization", "Bearer " + ownerToken))
        .andExpect(status().isConflict());

    // Reassign back to analyst, then deletion succeeds
    JsonNode roles =
        mapper.readTree(
            mvc.perform(
                    get("/api/v1/orgs/" + orgId + "/roles")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
    String analystRoleId = null;
    for (JsonNode r : roles.path("items")) {
      if ("analyst".equals(r.path("code").asText())) analystRoleId = r.path("id").asText();
    }
    mvc.perform(
            put("/api/v1/orgs/" + orgId + "/rbac/members/" + memberId)
                .header("Authorization", "Bearer " + ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"roleId\":\"" + analystRoleId + "\"}"))
        .andExpect(status().isOk());

    mvc.perform(
            delete("/api/v1/orgs/" + orgId + "/roles/" + customRoleId)
                .header("Authorization", "Bearer " + ownerToken))
        .andExpect(status().isOk());
  }

  @Test
  void platformSupportGrantRequiresMfaWorksAcrossOrgAndBlocksDeletedOrg() throws Exception {
    JsonNode owner = register("sup-owner");
    String ownerToken = owner.path("token").asText();
    String orgId = owner.path("organizations").get(0).path("orgId").asText();

    JsonNode support = register("sup-agent");
    String supportToken = support.path("token").asText();
    String supportId = support.path("user").path("id").asText();
    String supportEmail = support.path("user").path("email").asText();
    jdbc.update("INSERT INTO lo_platform_support (user_id, active) VALUES (?, TRUE)", supportId);

    // Grant support access to org
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/support-access")
                .header("Authorization", "Bearer " + ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"supportUserId\":\"" + supportId + "\",\"hours\":4,\"reason\":\"Investigating sync\"}"))
        .andExpect(status().isOk());

    // Without MFA enrolled, platform support must be blocked on org endpoints (403)
    mvc.perform(
            get("/api/v1/orgs/" + orgId + "/leads")
                .header("Authorization", "Bearer " + supportToken))
        .andExpect(status().isForbidden());

    // Enroll MFA for platform support
    MvcResult enrolled =
        mvc.perform(post("/api/v1/auth/mfa/enroll").header("Authorization", "Bearer " + supportToken))
            .andExpect(status().isOk())
            .andReturn();
    String secret = mapper.readTree(enrolled.getResponse().getContentAsString()).path("secret").asText();
    mvc.perform(
            post("/api/v1/auth/mfa/confirm")
                .header("Authorization", "Bearer " + supportToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + totp(secret) + "\"}"))
        .andExpect(status().isOk());

    // Now platform support can read org access & leads with active support grant
    mvc.perform(
            get("/api/v1/orgs/" + orgId + "/access")
                .header("Authorization", "Bearer " + supportToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.roleCode").value("platform_support"));
    mvc.perform(
            get("/api/v1/orgs/" + orgId + "/leads")
                .header("Authorization", "Bearer " + supportToken))
        .andExpect(status().isOk());

    // Soft-delete org; support access must immediately be blocked (404)
    String orgName = owner.path("organizations").get(0).path("orgName").asText();
    mvc.perform(
            delete("/api/v1/orgs/" + orgId)
                .header("Authorization", "Bearer " + ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmation\":\"" + orgName + "\"}"))
        .andExpect(status().isOk());

    mvc.perform(
            get("/api/v1/orgs/" + orgId + "/access")
                .header("Authorization", "Bearer " + supportToken))
        .andExpect(status().isNotFound());
  }

  @Test
  void crossTenantIdManipulationIsBlockedAcrossOrgResources() throws Exception {
    JsonNode orgAOwner = register("tenant-a");
    String tokenA = orgAOwner.path("token").asText();
    String orgA = orgAOwner.path("organizations").get(0).path("orgId").asText();

    JsonNode orgBOwner = register("tenant-b");
    String tokenB = orgBOwner.path("token").asText();
    String orgB = orgBOwner.path("organizations").get(0).path("orgId").asText();

    // Create resources inside org B: an invitation and a team
    mvc.perform(
            post("/api/v1/orgs/" + orgB + "/invitations")
                .header("Authorization", "Bearer " + tokenB)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"b-invite@example.com\",\"role\":\"analyst\"}"))
        .andExpect(status().isOk());
    MvcResult invBList =
        mvc.perform(
                get("/api/v1/orgs/" + orgB + "/invitations")
                    .header("Authorization", "Bearer " + tokenB))
            .andExpect(status().isOk())
            .andReturn();
    String invBId =
        mapper.readTree(invBList.getResponse().getContentAsString()).path("items").get(0).path("id").asText();

    MvcResult teamB =
        mvc.perform(
                post("/api/v1/orgs/" + orgB + "/teams")
                    .header("Authorization", "Bearer " + tokenB)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"Org B Core\"}"))
            .andExpect(status().isOk())
            .andReturn();
    String teamBId = mapper.readTree(teamB.getResponse().getContentAsString()).path("id").asText();

    // Org A owner attempting direct org B endpoints must get 403
    mvc.perform(get("/api/v1/orgs/" + orgB + "/profile").header("Authorization", "Bearer " + tokenA))
        .andExpect(status().isForbidden());
    mvc.perform(
            put("/api/v1/orgs/" + orgB + "/profile")
                .header("Authorization", "Bearer " + tokenA)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Hijacked\"}"))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/orgs/" + orgB + "/invitations").header("Authorization", "Bearer " + tokenA))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/orgs/" + orgB + "/billing").header("Authorization", "Bearer " + tokenA))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/orgs/" + orgB + "/leads").header("Authorization", "Bearer " + tokenA))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/orgs/" + orgB + "/meta/status").header("Authorization", "Bearer " + tokenA))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/orgs/" + orgB + "/ai/credentials").header("Authorization", "Bearer " + tokenA))
        .andExpect(status().isForbidden());

    // Org A owner passing org B resource IDs under org A path must fail with 404 (no cross-tenant mutation)
    mvc.perform(
            post("/api/v1/orgs/" + orgA + "/invitations/" + invBId + "/resend")
                .header("Authorization", "Bearer " + tokenA))
        .andExpect(status().isNotFound());
    mvc.perform(
            delete("/api/v1/orgs/" + orgA + "/invitations/" + invBId)
                .header("Authorization", "Bearer " + tokenA))
        .andExpect(status().isNotFound());
    mvc.perform(
            put("/api/v1/orgs/" + orgA + "/teams/" + teamBId)
                .header("Authorization", "Bearer " + tokenA)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Tampered\"}"))
        .andExpect(status().isNotFound());
  }

  @Test
  void dtoValidationRejectsMalformedPayloadsWith400() throws Exception {
    JsonNode owner = register("val-owner");
    String token = owner.path("token").asText();
    String orgId = owner.path("organizations").get(0).path("orgId").asText();

    // Invalid email on register
    mvc.perform(
            post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"not-an-email\",\"password\":\"short\",\"fullName\":\"A\",\"orgName\":\"B\"}"))
        .andExpect(status().isBadRequest());

    // Blank role name
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/roles")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"\",\"permissions\":[]}"))
        .andExpect(status().isBadRequest());

    // Support grant with invalid email / hours out of bounds
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/support-access")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"supportEmail\":\"bad\",\"hours\":999,\"reason\":\"\"}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void rateLimitFilterCoversEmailVerifyAndLegacyMemberInviteEndpoint() {
    RateLimitFilter filter = new RateLimitFilter();
    assertThat(RateLimitFilter.isSensitiveAuthPath("/api/v1/auth/email/verify")).isTrue();
    MockHttpServletRequest emailVerify = new MockHttpServletRequest("POST", "/api/v1/auth/email/verify");
    assertThat(filter.shouldNotFilter(emailVerify)).isFalse();
    MockHttpServletRequest legacyInvite = new MockHttpServletRequest("POST", "/api/v1/orgs/org-1/members");
    assertThat(filter.shouldNotFilter(legacyInvite)).isFalse();
    MockHttpServletRequest getMembers = new MockHttpServletRequest("GET", "/api/v1/orgs/org-1/members");
    assertThat(filter.shouldNotFilter(getMembers)).isTrue();
  }

  private JsonNode register(String prefix) throws Exception {
    String email = prefix + "-" + System.nanoTime() + "@example.com";
    MvcResult res =
        mvc.perform(
                post("/api/v1/auth/register")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"email\":\""
                            + email
                            + "\",\"password\":\"password123\",\"fullName\":\"Test User\",\"organizationName\":\"Org "
                            + prefix
                            + "\"}"))
            .andExpect(status().isOk())
            .andReturn();
    return mapper.readTree(res.getResponse().getContentAsString());
  }

  private static String totp(String base32Secret) throws Exception {
    byte[] key = base32Decode(base32Secret);
    long step = System.currentTimeMillis() / 1000L / 30L;
    Mac mac = Mac.getInstance("HmacSHA1");
    mac.init(new SecretKeySpec(key, "HmacSHA1"));
    byte[] hash = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
    int offset = hash[hash.length - 1] & 0x0f;
    int binary =
        ((hash[offset] & 0x7f) << 24)
            | ((hash[offset + 1] & 0xff) << 16)
            | ((hash[offset + 2] & 0xff) << 8)
            | (hash[offset + 3] & 0xff);
    return String.format("%06d", binary % 1_000_000);
  }

  private static byte[] base32Decode(String s) {
    String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    String clean = s.toUpperCase().replaceAll("[^A-Z2-7]", "");
    byte[] out = new byte[clean.length() * 5 / 8];
    int buffer = 0, bits = 0, idx = 0;
    for (int i = 0; i < clean.length(); i++) {
      buffer = (buffer << 5) | alphabet.indexOf(clean.charAt(i));
      bits += 5;
      if (bits >= 8) {
        out[idx++] = (byte) ((buffer >> (bits - 8)) & 0xff);
        bits -= 8;
      }
    }
    return out;
  }
}
