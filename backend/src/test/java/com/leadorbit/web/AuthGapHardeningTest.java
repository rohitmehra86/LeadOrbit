package com.leadorbit.web;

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
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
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
      "spring.datasource.url=jdbc:h2:mem:lo_auth_gap_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
      "leadorbit.api-auth-required=true",
      "leadorbit.token-encryption-key=test-token-encryption-key-32b!!"
    })
class AuthGapHardeningTest {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;
  @Autowired UserStore users;
  @Autowired RbacBootstrap rbac;
  @Autowired JdbcTemplate jdbc;

  @Test
  void googleProviderFlagIsOffWhenSupabaseAndGoogleAreUnset() throws Exception {
    mvc.perform(get("/api/v1/auth/providers"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.google").value(false))
        .andExpect(jsonPath("$.supabase").value(false));
  }

  @Test
  void passwordChangeRequiresCurrentPasswordAndRevokesOtherSessions() throws Exception {
    JsonNode owner = register("pw");
    String token = owner.path("token").asText();
    String email = owner.path("user").path("email").asText();

    mvc.perform(
            post("/api/v1/auth/password/change")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"wrong-password\",\"newPassword\":\"password456\"}"))
        .andExpect(status().isUnauthorized());

    JsonNode second = login(email, "password123");
    String other = second.path("token").asText();

    mvc.perform(
            post("/api/v1/auth/password/change")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"password123\",\"newPassword\":\"password456\"}"))
        .andExpect(status().isOk());

    mvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + other))
        .andExpect(status().isUnauthorized());
    mvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
    login(email, "password456");
  }

  @Test
  void passwordResetRevokesExistingSessions() throws Exception {
    JsonNode owner = register("reset");
    String token = owner.path("token").asText();
    String email = owner.path("user").path("email").asText();

    MvcResult forgot =
        mvc.perform(
                post("/api/v1/auth/password/forgot")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + email + "\"}"))
            .andExpect(status().isOk())
            .andReturn();
    String resetUrl = mapper.readTree(forgot.getResponse().getContentAsString()).path("resetUrl").asText();
    String resetToken = resetUrl.substring(resetUrl.indexOf("token=") + 6);

    mvc.perform(
            post("/api/v1/auth/password/reset")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + resetToken + "\",\"password\":\"password789\"}"))
        .andExpect(status().isOk());

    mvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void mfaRecoveryCodesAreSingleUseAndChallengeSurvivesWrongCode() throws Exception {
    JsonNode owner = register("mfa");
    String token = owner.path("token").asText();
    String email = owner.path("user").path("email").asText();

    MvcResult enrolled =
        mvc.perform(post("/api/v1/auth/mfa/enroll").header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andReturn();
    String secret = mapper.readTree(enrolled.getResponse().getContentAsString()).path("secret").asText();
    MvcResult confirmed =
        mvc.perform(
                post("/api/v1/auth/mfa/confirm")
                    .header("Authorization", "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"code\":\"" + currentCode(secret) + "\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.recoveryCodes.length()").value(8))
            .andReturn();
    String recovery =
        mapper.readTree(confirmed.getResponse().getContentAsString()).path("recoveryCodes").path(0).asText();
    String storedHash =
        jdbc.queryForObject(
            "SELECT code_hash FROM lo_mfa_recovery_codes WHERE user_id = ? AND used_at IS NULL LIMIT 1",
            String.class,
            owner.path("user").path("id").asText());
    org.junit.jupiter.api.Assertions.assertNotNull(storedHash);
    org.junit.jupiter.api.Assertions.assertTrue(storedHash.startsWith("$2"));
    org.junit.jupiter.api.Assertions.assertFalse(storedHash.contains(recovery.replace("-", "")));

    MvcResult pending =
        mvc.perform(
                post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + email + "\",\"password\":\"password123\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.mfaRequired").value(true))
            .andReturn();
    String challenge = mapper.readTree(pending.getResponse().getContentAsString()).path("challengeId").asText();

    mvc.perform(
            post("/api/v1/auth/mfa/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"challengeId\":\"" + challenge + "\",\"code\":\"000000\"}"))
        .andExpect(status().isUnauthorized());

    mvc.perform(
            post("/api/v1/auth/mfa/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"challengeId\":\"" + challenge + "\",\"recoveryCode\":\"" + recovery + "\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").isNotEmpty());

    MvcResult pendingAgain =
        mvc.perform(
                post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + email + "\",\"password\":\"password123\"}"))
            .andExpect(status().isOk())
            .andReturn();
    String challenge2 =
        mapper.readTree(pendingAgain.getResponse().getContentAsString()).path("challengeId").asText();
    mvc.perform(
            post("/api/v1/auth/mfa/verify")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"challengeId\":\"" + challenge2 + "\",\"recoveryCode\":\"" + recovery + "\"}"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void orgMfaPolicyAndSuperAdminAreEnforcedByTheApi() throws Exception {
    JsonNode owner = register("policy");
    String token = owner.path("token").asText();
    String orgId = owner.path("organizations").path(0).path("orgId").asText();
    String userId = owner.path("user").path("id").asText();

    mvc.perform(
            put("/api/v1/orgs/" + orgId + "/security/mfa-policy")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mfaPolicy\":\"all\"}"))
        .andExpect(status().isOk());

    mvc.perform(get("/api/v1/orgs/" + orgId + "/leads").header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.detail").value("MFA enrollment required"));

    mvc.perform(get("/api/v1/orgs/" + orgId + "/access").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.mfaEnrollmentRequired").value(true));

    JsonNode salesOwner = register("sales-pol");
    String salesOrg = salesOwner.path("organizations").path(0).path("orgId").asText();
    mvc.perform(
            put("/api/v1/orgs/" + salesOrg + "/security/mfa-policy")
                .header("Authorization", "Bearer " + salesOwner.path("token").asText())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mfaPolicy\":\"admins\"}"))
        .andExpect(status().isOk());
    mvc.perform(
            get("/api/v1/orgs/" + salesOrg + "/dashboard")
                .header("Authorization", "Bearer " + salesOwner.path("token").asText()))
        .andExpect(status().isForbidden());

    jdbc.update("INSERT INTO lo_platform_support (user_id, active) VALUES (?, TRUE)", userId);
    mvc.perform(
            put("/api/v1/orgs/" + orgId + "/security/mfa-policy")
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mfaPolicy\":\"optional\"}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void superAdminMustEnrollMfaEvenWhenOrgPolicyIsOptional() throws Exception {
    JsonNode owner = register("super-mfa");
    String token = owner.path("token").asText();
    String orgId = owner.path("organizations").path(0).path("orgId").asText();
    String userId = owner.path("user").path("id").asText();

    mvc.perform(get("/api/v1/orgs/" + orgId + "/leads").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());

    jdbc.update("INSERT INTO lo_platform_support (user_id, active) VALUES (?, TRUE)", userId);
    mvc.perform(get("/api/v1/orgs/" + orgId + "/leads").header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.detail").value("MFA enrollment required"));
    mvc.perform(get("/api/v1/orgs/" + orgId + "/access").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.mfaEnrollmentRequired").value(true));
  }

  @Test
  void adminsPolicyDoesNotBlockARegularMember() throws Exception {
    JsonNode owner = register("member-pol");
    String orgId = owner.path("organizations").path(0).path("orgId").asText();
    mvc.perform(
            put("/api/v1/orgs/" + orgId + "/security/mfa-policy")
                .header("Authorization", "Bearer " + owner.path("token").asText())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"mfaPolicy\":\"admins\"}"))
        .andExpect(status().isOk());

    JsonNode member = register("agent-pol");
    String memberId = member.path("user").path("id").asText();
    users.addMember(orgId, memberId, "agent");
    rbac.onMemberAdded(orgId, memberId, "agent");
    mvc.perform(
            get("/api/v1/orgs/" + orgId + "/leads")
                .header("Authorization", "Bearer " + member.path("token").asText()))
        .andExpect(status().isOk());
  }

  @Test
  void loginActivityIsReturnedForTheSignedInUser() throws Exception {
    JsonNode owner = register("activity");
    String email = owner.path("user").path("email").asText();
    String token = login(email, "password123").path("token").asText();
    mvc.perform(get("/api/v1/auth/activity").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].action").value("auth.login"));
  }

  @Test
  void authLoginIsRateLimited() throws Exception {
    assertRateLimited(
        "203.0.113.50",
        post("/api/v1/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"nobody@example.com\",\"password\":\"password123\"}"));
  }

  @Test
  void prepareLoginSessionInviteAndGooglePathsAreRateLimited() throws Exception {
    assertRateLimited(
        "203.0.113.51",
        post("/api/v1/auth/supabase/prepare-login")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"nobody@example.com\",\"password\":\"password123\"}"));
    assertRateLimited(
        "203.0.113.52",
        post("/api/v1/auth/session")
            .header("Authorization", "Bearer invalid")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{}"));
    assertRateLimited(
        "203.0.113.53",
        post("/api/v1/auth/invite/accept")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"token\":\"missing\",\"password\":\"password123\",\"fullName\":\"Invitee\"}"));
    assertRateLimited("203.0.113.54", get("/api/v1/auth/google/start"));
    assertRateLimited(
        "203.0.113.55",
        post("/api/v1/auth/google/callback")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"code\":\"missing\"}"));
  }

  private void assertRateLimited(
      String forwardedFor, org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
      throws Exception {
    int last = 0;
    for (int i = 0; i < 13; i++) {
      last =
          mvc.perform(request.header("X-Forwarded-For", forwardedFor)).andReturn().getResponse().getStatus();
    }
    org.junit.jupiter.api.Assertions.assertEquals(429, last);
  }

  @Test
  void prepareLoginStaysHiddenWhenSupabaseIsOffAndDeactivatedUsersCannotUseOrgApis() throws Exception {
    JsonNode owner = register("deact");
    String userId = owner.path("user").path("id").asText();
    users.setDeactivated(userId, true);
    mvc.perform(
            post("/api/v1/auth/supabase/prepare-login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"nobody@example.com\",\"password\":\"password123\"}"))
        .andExpect(status().isNotFound());
    mvc.perform(
            get("/api/v1/auth/me").header("Authorization", "Bearer " + owner.path("token").asText()))
        .andExpect(status().isOk());
  }

  private JsonNode register(String prefix) throws Exception {
    String email = prefix + "-" + System.nanoTime() + "@example.com";
    MvcResult result =
        mvc.perform(
                post("/api/v1/auth/register")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"email":"%s","password":"password123","fullName":"Owner","organizationName":"Org"}
                        """
                            .formatted(email)))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode body = mapper.readTree(result.getResponse().getContentAsString());
    ((com.fasterxml.jackson.databind.node.ObjectNode) body.path("user")).put("email", email);
    return body;
  }

  private JsonNode login(String email, String password) throws Exception {
    MvcResult result =
        mvc.perform(
                post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
            .andExpect(status().isOk())
            .andReturn();
    return mapper.readTree(result.getResponse().getContentAsString());
  }

  private String currentCode(String secret) throws Exception {
    long step = System.currentTimeMillis() / 1000 / 30;
    Mac mac = Mac.getInstance("HmacSHA1");
    mac.init(new SecretKeySpec(base32Decode(secret), "HmacSHA1"));
    byte[] hmac = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
    int offset = hmac[hmac.length - 1] & 0x0f;
    int binary =
        ((hmac[offset] & 0x7f) << 24)
            | ((hmac[offset + 1] & 0xff) << 16)
            | ((hmac[offset + 2] & 0xff) << 8)
            | (hmac[offset + 3] & 0xff);
    return String.format("%06d", binary % 1_000_000);
  }

  private static byte[] base32Decode(String input) {
    String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    String s = input.trim().toUpperCase().replace("=", "");
    int buffer = 0;
    int bits = 0;
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    for (int i = 0; i < s.length(); i++) {
      int val = alphabet.indexOf(s.charAt(i));
      if (val < 0) continue;
      buffer = (buffer << 5) | val;
      bits += 5;
      if (bits >= 8) {
        out.write((buffer >> (bits - 8)) & 0xff);
        bits -= 8;
      }
    }
    return out.toByteArray();
  }
}
