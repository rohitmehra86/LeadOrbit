package com.leadorbit.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.store.AuthTokenStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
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
      "spring.datasource.url=jdbc:h2:mem:lo_enterprise_org_rbac_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
      "leadorbit.api-auth-required=true",
      "leadorbit.token-encryption-key=test-token-encryption-key-32b!!"
    })
class EnterpriseOrgRbacSecurityTest {

  private static final AtomicInteger IP_SEQ = new AtomicInteger(10);

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;
  @Autowired JdbcTemplate jdbc;

  @Test
  void userCanCreateMultipleOrgsAndHoldIndependentPermissionsPerOrg() throws Exception {
    String ip = nextIp();
    JsonNode alice = register("multi-alice", "Alice Org A", ip);
    String aliceToken = alice.path("token").asText();
    String orgA = alice.path("organizations").get(0).path("orgId").asText();

    // Create a second organization; creator automatically becomes Owner.
    MvcResult secondOrgRes =
        mvc.perform(
                post("/api/v1/orgs")
                    .header("Authorization", "Bearer " + aliceToken)
                    .header("X-Forwarded-For", ip)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"name\":\"Alice Org B\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.role").value("owner"))
            .andReturn();
    String orgB = mapper.readTree(secondOrgRes.getResponse().getContentAsString()).path("id").asText();

    // Bob creates Org C and invites Alice as Analyst.
    JsonNode bob = register("multi-bob", "Bob Org C", nextIp());
    String bobToken = bob.path("token").asText();
    String orgC = bob.path("organizations").get(0).path("orgId").asText();
    String aliceEmail = alice.path("user").path("email").asText();

    String inviteToken = invite(orgC, bobToken, aliceEmail, "analyst", nextIp());
    mvc.perform(
            post("/api/v1/auth/invite/accept")
                .header("Authorization", "Bearer " + aliceToken)
                .header("X-Forwarded-For", nextIp())
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("token", inviteToken))))
        .andExpect(status().isOk());

    // /auth/me lists all three organizations with independent roles.
    mvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + aliceToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.organizations.length()").value(3));

    // Alice is Owner in Org A and Org B, but Analyst in Org C.
    mvc.perform(get("/api/v1/orgs/" + orgA + "/access").header("Authorization", "Bearer " + aliceToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.owner").value(true));
    mvc.perform(get("/api/v1/orgs/" + orgB + "/access").header("Authorization", "Bearer " + aliceToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.owner").value(true));
    mvc.perform(get("/api/v1/orgs/" + orgC + "/access").header("Authorization", "Bearer " + aliceToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.owner").value(false))
        .andExpect(jsonPath("$.roleCode").value("analyst"));

    // Alice can update Org A profile and view billing in Org A, but cannot update Org C profile or manage billing in Org C.
    mvc.perform(
            put("/api/v1/orgs/" + orgA + "/profile")
                .header("Authorization", "Bearer " + aliceToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Alice Org A Renamed\"}"))
        .andExpect(status().isOk());
    mvc.perform(
            put("/api/v1/orgs/" + orgC + "/profile")
                .header("Authorization", "Bearer " + aliceToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Hijacked\"}"))
        .andExpect(status().isForbidden());
    mvc.perform(
            post("/api/v1/orgs/" + orgC + "/billing/checkout")
                .header("Authorization", "Bearer " + aliceToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"planCode\":\"growth\"}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void ownerTransferLastOwnerProtectionAndAdminCannotModifyOwner() throws Exception {
    String ip = nextIp();
    JsonNode owner = register("transfer-owner", "Transfer Org", ip);
    String ownerToken = owner.path("token").asText();
    String ownerId = owner.path("user").path("id").asText();
    String orgId = owner.path("organizations").get(0).path("orgId").asText();

    // Last owner cannot be deactivated or removed.
    mvc.perform(
            put("/api/v1/orgs/" + orgId + "/rbac/members/" + ownerId)
                .header("Authorization", "Bearer " + ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"deactivated\"}"))
        .andExpect(status().isBadRequest());
    mvc.perform(
            delete("/api/v1/orgs/" + orgId + "/rbac/members/" + ownerId)
                .header("Authorization", "Bearer " + ownerToken))
        .andExpect(status().isBadRequest());

    // Self-transfer is rejected so org can never be left with zero owners.
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/ownership/transfer")
                .header("Authorization", "Bearer " + ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("newOwnerUserId", ownerId))))
        .andExpect(status().isBadRequest());

    // Invite an Admin and accept.
    JsonNode admin = register("transfer-admin", "Admin Own Org", nextIp());
    String adminToken = admin.path("token").asText();
    String adminId = admin.path("user").path("id").asText();
    String adminEmail = admin.path("user").path("email").asText();
    String adminInvite = invite(orgId, ownerToken, adminEmail, "organization_admin", nextIp());
    mvc.perform(
            post("/api/v1/auth/invite/accept")
                .header("Authorization", "Bearer " + adminToken)
                .header("X-Forwarded-For", nextIp())
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("token", adminInvite))))
        .andExpect(status().isOk());

    // Admin cannot delete the organization, transfer ownership, or deactivate/remove the Owner.
    mvc.perform(
            delete("/api/v1/orgs/" + orgId)
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmation\":\"Transfer Org\"}"))
        .andExpect(status().isForbidden());
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/ownership/transfer")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("newOwnerUserId", adminId))))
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

    // Deactivated member cannot receive ownership transfer.
    mvc.perform(
            put("/api/v1/orgs/" + orgId + "/rbac/members/" + adminId)
                .header("Authorization", "Bearer " + ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"deactivated\"}"))
        .andExpect(status().isOk());
    // Deactivated member is excluded from /auth/me memberships and denied OrgAccessService / RBAC endpoints.
    mvc.perform(get("/api/v1/orgs/" + orgId + "/settings").header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isForbidden());
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/ownership/transfer")
                .header("Authorization", "Bearer " + ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("newOwnerUserId", adminId))))
        .andExpect(status().isBadRequest());

    // Reactivate admin and transfer ownership cleanly.
    mvc.perform(
            put("/api/v1/orgs/" + orgId + "/rbac/members/" + adminId)
                .header("Authorization", "Bearer " + ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"active\"}"))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/ownership/transfer")
                .header("Authorization", "Bearer " + ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("newOwnerUserId", adminId))))
        .andExpect(status().isOk());

    // New owner is Owner; previous owner is now Admin and cannot delete the org.
    mvc.perform(get("/api/v1/orgs/" + orgId + "/access").header("Authorization", "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.owner").value(true));
    mvc.perform(get("/api/v1/orgs/" + orgId + "/access").header("Authorization", "Bearer " + ownerToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.owner").value(false))
        .andExpect(jsonPath("$.roleCode").value("organization_admin"));
    mvc.perform(
            delete("/api/v1/orgs/" + orgId)
                .header("Authorization", "Bearer " + ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmation\":\"Transfer Org\"}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void invitationSecurityPreventsEscalationReplayEmailMismatchAndEnforcesSeats() throws Exception {
    JsonNode owner = register("inv-sec-owner", "Invite Sec Org", nextIp());
    String ownerToken = owner.path("token").asText();
    String orgId = owner.path("organizations").get(0).path("orgId").asText();

    // Owner role cannot be invited via /invitations OR legacy /members.
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/invitations")
                .header("Authorization", "Bearer " + ownerToken)
                .header("X-Forwarded-For", nextIp())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"escalate@example.com\",\"role\":\"organization_owner\"}"))
        .andExpect(status().isBadRequest());
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/members")
                .header("Authorization", "Bearer " + ownerToken)
                .header("X-Forwarded-For", nextIp())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"escalate2@example.com\",\"role\":\"owner\"}"))
        .andExpect(status().isBadRequest());

    // Create single invite and verify token is stored hashed only.
    String inviteeEmail = "fresh-invitee-" + System.nanoTime() + "@example.com";
    String rawToken = invite(orgId, ownerToken, inviteeEmail, "sales_executive", nextIp());
    String storedHash =
        jdbc.queryForObject(
            "SELECT token_hash FROM lo_org_invitations WHERE org_id = ? AND email = ?",
            String.class,
            orgId,
            inviteeEmail);
    assertNotEquals(rawToken, storedHash);
    assertEquals(AuthTokenStore.hash(rawToken), storedHash);

    // Duplicate pending invitation is blocked with 409.
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/invitations")
                .header("Authorization", "Bearer " + ownerToken)
                .header("X-Forwarded-For", nextIp())
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("email", inviteeEmail, "role", "sales_executive"))))
        .andExpect(status().isConflict());

    // Existing user with different email cannot accept someone else's invitation.
    JsonNode wrongUser = register("inv-wrong-user", "Wrong Org", nextIp());
    String wrongToken = wrongUser.path("token").asText();
    // Create an invite specifically for an existing user (wrongUser2) and try accepting with wrongUser.
    JsonNode rightUser = register("inv-right-user", "Right Org", nextIp());
    String rightEmail = rightUser.path("user").path("email").asText();
    String rightInviteToken = invite(orgId, ownerToken, rightEmail, "sales_executive", nextIp());
    mvc.perform(
            post("/api/v1/auth/invite/accept")
                .header("Authorization", "Bearer " + wrongToken)
                .header("X-Forwarded-For", nextIp())
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("token", rightInviteToken))))
        .andExpect(status().isForbidden());

    // New user accepts the first invitation, then replay is rejected.
    mvc.perform(
            post("/api/v1/auth/invite/accept")
                .header("X-Forwarded-For", nextIp())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    mapper.writeValueAsString(
                        Map.of(
                            "token", rawToken,
                            "password", "password123",
                            "fullName", "Fresh Invitee"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.user.email").value(inviteeEmail));

    mvc.perform(
            post("/api/v1/auth/invite/accept")
                .header("X-Forwarded-For", nextIp())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    mapper.writeValueAsString(
                        Map.of(
                            "token", rawToken,
                            "password", "password123",
                            "fullName", "Fresh Invitee"))))
        .andExpect(status().isBadRequest());

    // Bulk invite rejects > 50 emails.
    List<String> tooMany = new ArrayList<>();
    for (int i = 0; i < 51; i++) {
      tooMany.add("bulk" + i + "@example.com");
    }
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/invitations/bulk")
                .header("Authorization", "Bearer " + ownerToken)
                .header("X-Forwarded-For", nextIp())
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("emails", tooMany, "role", "analyst"))))
        .andExpect(status().isBadRequest());

    // Trial plan starts at 3 seats (owner + fresh invitee + pending rightInvite = 3).
    // A 4th invite must be rejected with 402 (pending invites count toward seat quota).
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/invitations")
                .header("Authorization", "Bearer " + ownerToken)
                .header("X-Forwarded-For", nextIp())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"over-quota@example.com\",\"role\":\"analyst\"}"))
        .andExpect(status().isPaymentRequired());

    // Mark the pending rightInvite expired (frees 1 seat -> 2/3 used).
    String rightInviteId =
        jdbc.queryForObject(
            "SELECT id FROM lo_org_invitations WHERE org_id = ? AND email = ?",
            String.class,
            orgId,
            rightEmail);
    jdbc.update(
        "UPDATE lo_org_invitations SET status = 'expired', expires_at = TIMESTAMP '2020-01-01 00:00:00' WHERE id = ?",
        rightInviteId);

    // Bulk invite deduplicates addresses in the request, skips already-member email, and uses the remaining 1 seat (3/3).
    String bulkA = "bulk-a-" + System.nanoTime() + "@example.com";
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/invitations/bulk")
                .header("Authorization", "Bearer " + ownerToken)
                .header("X-Forwarded-For", nextIp())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    mapper.writeValueAsString(
                        Map.of("emails", List.of(bulkA, bulkA, inviteeEmail), "role", "analyst"))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.invitedCount").value(1))
        .andExpect(jsonPath("$.items[1].status").value("duplicate_in_request"))
        .andExpect(jsonPath("$.items[2].status").value("not_invited"));

    // Now all 3 seats are full again (owner + fresh invitee + pending bulkA); resending the expired invite must fail with 402.
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/invitations/" + rightInviteId + "/resend")
                .header("Authorization", "Bearer " + ownerToken)
                .header("X-Forwarded-For", nextIp()))
        .andExpect(status().isPaymentRequired());
  }

  @Test
  void teamMembershipNeverGrantsOrgPermissionsAndRemovingMemberClearsTeamManager() throws Exception {
    JsonNode owner = register("team-sec-owner", "Team Sec Org", nextIp());
    String ownerToken = owner.path("token").asText();
    String orgId = owner.path("organizations").get(0).path("orgId").asText();

    JsonNode sales = register("team-sec-sales", "Sales Own Org", nextIp());
    String salesToken = sales.path("token").asText();
    String salesId = sales.path("user").path("id").asText();
    String salesEmail = sales.path("user").path("email").asText();

    String invToken = invite(orgId, ownerToken, salesEmail, "sales_executive", nextIp());
    mvc.perform(
            post("/api/v1/auth/invite/accept")
                .header("Authorization", "Bearer " + salesToken)
                .header("X-Forwarded-For", nextIp())
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("token", invToken))))
        .andExpect(status().isOk());

    // Create team with sales user as both member and team manager.
    MvcResult teamRes =
        mvc.perform(
                post("/api/v1/orgs/" + orgId + "/teams")
                    .header("Authorization", "Bearer " + ownerToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        mapper.writeValueAsString(
                            Map.of(
                                "name", "North Desk",
                                "memberIds", List.of(salesId),
                                "managerUserId", salesId))))
            .andExpect(status().isOk())
            .andReturn();
    String teamId = mapper.readTree(teamRes.getResponse().getContentAsString()).path("id").asText();

    // Being a team member / team manager must NOT auto-grant org-level permissions.
    mvc.perform(
            put("/api/v1/orgs/" + orgId + "/profile")
                .header("Authorization", "Bearer " + salesToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Unauthorized Rename\"}"))
        .andExpect(status().isForbidden());
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/invitations")
                .header("Authorization", "Bearer " + salesToken)
                .header("X-Forwarded-For", nextIp())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"unauth@example.com\",\"role\":\"analyst\"}"))
        .andExpect(status().isForbidden());
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/teams")
                .header("Authorization", "Bearer " + salesToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Rogue Team\"}"))
        .andExpect(status().isForbidden());

    // Removing the member from the organization clears lo_teams.manager_user_id.
    mvc.perform(
            delete("/api/v1/orgs/" + orgId + "/rbac/members/" + salesId)
                .header("Authorization", "Bearer " + ownerToken))
        .andExpect(status().isOk());
    String managerAfterRemove =
        jdbc.queryForObject(
            "SELECT manager_user_id FROM lo_teams WHERE id = ?", String.class, teamId);
    assertNull(managerAfterRemove);

    // Deleting a non-existent or foreign team returns 404.
    mvc.perform(
            delete("/api/v1/orgs/" + orgId + "/teams/non-existent-team-id")
                .header("Authorization", "Bearer " + ownerToken))
        .andExpect(status().isNotFound());
    mvc.perform(
            delete("/api/v1/orgs/" + orgId + "/teams/" + teamId)
                .header("Authorization", "Bearer " + ownerToken))
        .andExpect(status().isOk());
  }

  private JsonNode register(String prefix, String orgName, String ip) throws Exception {
    String email = prefix + "-" + System.nanoTime() + "@example.com";
    MvcResult result =
        mvc.perform(
                post("/api/v1/auth/register")
                    .header("X-Forwarded-For", ip)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        mapper.writeValueAsString(
                            Map.of(
                                "email", email,
                                "password", "password123",
                                "fullName", "Test " + prefix,
                                "organizationName", orgName))))
            .andExpect(status().isOk())
            .andReturn();
    return mapper.readTree(result.getResponse().getContentAsString());
  }

  private String invite(String orgId, String token, String email, String role, String ip)
      throws Exception {
    MvcResult res =
        mvc.perform(
                post("/api/v1/orgs/" + orgId + "/invitations")
                    .header("Authorization", "Bearer " + token)
                    .header("X-Forwarded-For", ip)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(mapper.writeValueAsString(Map.of("email", email, "role", role))))
            .andExpect(status().isOk())
            .andReturn();
    String acceptUrl = mapper.readTree(res.getResponse().getContentAsString()).path("acceptUrl").asText();
    return acceptUrl.substring(acceptUrl.indexOf("token=") + 6);
  }

  private static String nextIp() {
    int n = IP_SEQ.incrementAndGet();
    return "198.51.100." + ((n % 240) + 1);
  }
}
