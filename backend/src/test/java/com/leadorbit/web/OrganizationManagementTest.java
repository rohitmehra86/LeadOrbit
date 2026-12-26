package com.leadorbit.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(properties = {
    "spring.datasource.url=jdbc:h2:mem:lo_org_management_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
    "leadorbit.api-auth-required=true",
    "leadorbit.token-encryption-key=test-token-encryption-key-32b!!"
})
class OrganizationManagementTest {
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;

  @Test
  void organizationProfileIsTenantScopedAndCanBeUpdated() throws Exception {
    JsonNode owner = register("profile-owner");
    JsonNode other = register("profile-other");
    String ownerToken = owner.path("token").asText();
    String ownerOrg = owner.path("organizations").get(0).path("orgId").asText();
    String otherToken = other.path("token").asText();

    mvc.perform(get("/api/v1/orgs/" + ownerOrg + "/profile")
            .header("Authorization", "Bearer " + ownerToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(ownerOrg));

    mvc.perform(put("/api/v1/orgs/" + ownerOrg + "/profile")
            .header("Authorization", "Bearer " + ownerToken)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"name":"Updated Brokerage","slug":"updated-brokerage","logoUrl":"https://example.com/logo.png","businessType":"real_estate"}
                """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Updated Brokerage"))
        .andExpect(jsonPath("$.slug").value("updated-brokerage"));

    mvc.perform(get("/api/v1/orgs/" + ownerOrg + "/profile")
            .header("Authorization", "Bearer " + otherToken))
        .andExpect(status().isForbidden());
  }

  @Test
  void invitationsCanBeCreatedListedResentAndRevoked() throws Exception {
    JsonNode owner = register("invite-owner");
    String token = owner.path("token").asText();
    String orgId = owner.path("organizations").get(0).path("orgId").asText();

    MvcResult created = mvc.perform(post("/api/v1/orgs/" + orgId + "/invitations")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"email":"new-member@example.com","role":"sales_executive"}
                """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("pending"))
        .andReturn();
    JsonNode createBody = mapper.readTree(created.getResponse().getContentAsString());
    String originalAcceptUrl = createBody.path("acceptUrl").asText();
    String originalToken = originalAcceptUrl.substring(originalAcceptUrl.indexOf("token=") + 6);

    MvcResult listing = mvc.perform(get("/api/v1/orgs/" + orgId + "/invitations")
            .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].status").value("pending"))
        .andReturn();
    String invitationId = mapper.readTree(listing.getResponse().getContentAsString())
        .path("items").get(0).path("id").asText();

    mvc.perform(post("/api/v1/orgs/" + orgId + "/invitations/" + invitationId + "/resend")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{}"))
        .andExpect(status().isOk());

    // Resending invalidates the previous link; an outdated link must not fall back to legacy acceptance.
    mvc.perform(post("/api/v1/auth/invite/accept")
            .contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsString(java.util.Map.of(
                "token", originalToken, "password", "password123", "fullName", "New Member"))))
        .andExpect(status().isBadRequest());

    mvc.perform(delete("/api/v1/orgs/" + orgId + "/invitations/" + invitationId)
            .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());

    mvc.perform(get("/api/v1/orgs/" + orgId + "/invitations")
            .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].status").value("revoked"));
  }

  @Test
  void acceptingInviteForExistingAccountDoesNotChangeItsPassword() throws Exception {
    JsonNode owner = register("invite-existing-owner");
    JsonNode invitee = register("invite-existing-user");
    String ownerToken = owner.path("token").asText();
    String inviteeToken = invitee.path("token").asText();
    String orgId = owner.path("organizations").get(0).path("orgId").asText();
    String email = invitee.path("user").path("email").asText();

    MvcResult created = mvc.perform(post("/api/v1/orgs/" + orgId + "/invitations")
            .header("Authorization", "Bearer " + ownerToken)
            .contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsString(java.util.Map.of("email", email, "role", "sales_executive"))))
        .andExpect(status().isOk())
        .andReturn();

    String acceptUrl = mapper.readTree(created.getResponse().getContentAsString()).path("acceptUrl").asText();
    String inviteToken = acceptUrl.substring(acceptUrl.indexOf("token=") + 6);

    mvc.perform(post("/api/v1/auth/invite/accept")
            .header("Authorization", "Bearer " + inviteeToken)
            .contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsString(java.util.Map.of(
                "token", inviteToken, "password", "different-password", "fullName", "Existing User"))))
        .andExpect(status().isOk());

    mvc.perform(post("/api/v1/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsString(java.util.Map.of("email", email, "password", "password123"))))
        .andExpect(status().isOk());

    mvc.perform(post("/api/v1/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsString(java.util.Map.of("email", email, "password", "different-password"))))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void teamManagerMustBeAnOrganizationMemberAndIsReturnedWithTeam() throws Exception {
    JsonNode owner = register("team-manager");
    JsonNode otherOrgUser = register("team-manager-other");
    String token = owner.path("token").asText();
    String orgId = owner.path("organizations").get(0).path("orgId").asText();
    String userId = owner.path("user").path("id").asText();
    String foreignUserId = otherOrgUser.path("user").path("id").asText();

    MvcResult created = mvc.perform(post("/api/v1/orgs/" + orgId + "/teams")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsString(java.util.Map.of(
                "name", "Sales",
                "memberIds", java.util.List.of(userId),
                "managerUserId", userId))))
        .andExpect(status().isOk())
        .andReturn();
    String teamId = mapper.readTree(created.getResponse().getContentAsString()).path("id").asText();

    mvc.perform(get("/api/v1/orgs/" + orgId + "/teams")
            .header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].managerUserId").value(userId))
        .andExpect(jsonPath("$.items[0].memberIds[0]").value(userId));

    mvc.perform(put("/api/v1/orgs/" + orgId + "/teams/" + teamId)
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsString(java.util.Map.of(
                "name", "Sales",
                "managerUserId", foreignUserId))))
        .andExpect(status().isBadRequest());
  }

  @Test
  void invitationCannotBeAcceptedAfterOrganizationIsSoftDeleted() throws Exception {
    JsonNode owner = register("deleted-invite-owner");
    String token = owner.path("token").asText();
    String orgId = owner.path("organizations").get(0).path("orgId").asText();

    MvcResult created = mvc.perform(post("/api/v1/orgs/" + orgId + "/invitations")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"email":"pending-member@example.com","role":"sales_executive"}
                """))
        .andExpect(status().isOk())
        .andReturn();
    String acceptUrl = mapper.readTree(created.getResponse().getContentAsString()).path("acceptUrl").asText();
    String inviteToken = acceptUrl.substring(acceptUrl.indexOf("token=") + 6);

    mvc.perform(delete("/api/v1/orgs/" + orgId)
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsString(java.util.Map.of("confirmation", "Test Org"))))
        .andExpect(status().isOk());

    mvc.perform(post("/api/v1/auth/invite/accept")
            .contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsString(java.util.Map.of(
                "token", inviteToken, "password", "password123", "fullName", "Pending Member"))))
        .andExpect(status().isNotFound());
  }

  @Test
  void deletingOrganizationHidesItFromAllMembersAndPreservesSoftDeleteState() throws Exception {
    JsonNode owner = register("delete-org");
    String token = owner.path("token").asText();
    String orgId = owner.path("organizations").get(0).path("orgId").asText();

    mvc.perform(delete("/api/v1/orgs/" + orgId)
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"confirmation":"Test Org"}
                """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.deleted").value(true))
        .andExpect(jsonPath("$.retention").value("soft_deleted"));

    mvc.perform(get("/api/v1/orgs/" + orgId + "/profile")
            .header("Authorization", "Bearer " + token))
        .andExpect(status().isNotFound());
  }

  private JsonNode register(String prefix) throws Exception {
    String email = prefix + "-" + System.nanoTime() + "@example.com";
    MvcResult result = mvc.perform(post("/api/v1/auth/register")
            .contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsString(java.util.Map.of(
                "email", email,
                "password", "password123",
                "fullName", "Test User",
                "organizationName", "Test Org"))))
        .andExpect(status().isOk())
        .andReturn();
    return mapper.readTree(result.getResponse().getContentAsString());
  }
}
