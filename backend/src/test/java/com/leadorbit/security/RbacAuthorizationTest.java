package com.leadorbit.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.UserStore;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:lo_rbac_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
      "leadorbit.api-auth-required=true"
    })
class RbacAuthorizationTest {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;
  @Autowired UserStore users;
  @Autowired LeadStore leads;
  @Autowired PasswordEncoder encoder;
  @Autowired JdbcTemplate jdbc;
  @Autowired RbacBootstrap bootstrap;

  @Test
  void ownerCanManageRolesAndSalesCannotSeeUnassignedLeads() throws Exception {
    JsonNode owner = register("owner");
    String token = owner.path("token").asText();
    String orgId = owner.path("organizations").path(0).path("orgId").asText();
    bootstrap.ensureOrg(orgId);

    mvc.perform(get("/api/v1/orgs/" + orgId + "/roles").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(org.hamcrest.Matchers.greaterThanOrEqualTo(7)));

    String salesEmail = "sales-" + System.nanoTime() + "@example.com";
    var sales = users.create(salesEmail, encoder.encode("password123"), "Sales User");
    users.addMember(orgId, sales.id(), "agent");
    bootstrap.onMemberAdded(orgId, sales.id(), "agent");

    String leadId = UUID.randomUUID().toString();
    jdbc.update(
        """
        INSERT INTO lo_leads (id, org_id, full_name, email, phone, source, stage)
        VALUES (?, ?, 'Pat Lead', 'pat@example.com', '9999999999', 'landing_page', 'new')
        """,
        leadId,
        orgId);

    String salesToken = login(salesEmail);
    mvc.perform(get("/api/v1/orgs/" + orgId + "/leads").header("Authorization", "Bearer " + salesToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(0));

    mvc.perform(
            get("/api/v1/orgs/" + orgId + "/leads.csv").header("Authorization", "Bearer " + salesToken))
        .andExpect(status().isForbidden());

    mvc.perform(
            put("/api/v1/orgs/" + orgId + "/rbac/members/" + sales.id())
                .header("Authorization", "Bearer " + salesToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"active\"}"))
        .andExpect(status().isForbidden());

    JsonNode other = register("other");
    String otherOrg = other.path("organizations").path(0).path("orgId").asText();
    mvc.perform(get("/api/v1/orgs/" + otherOrg + "/leads").header("Authorization", "Bearer " + token))
        .andExpect(status().isForbidden());

    jdbc.update(
        "UPDATE lo_leads SET assigned_user_id = ? WHERE id = ?", sales.id(), leadId);
    mvc.perform(get("/api/v1/orgs/" + orgId + "/leads").header("Authorization", "Bearer " + salesToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(1));
  }

  @Test
  void marketingCannotReadCrmAndAnalystCannotWriteLeads() throws Exception {
    JsonNode owner = register("mkt-owner");
    String orgId = owner.path("organizations").path(0).path("orgId").asText();
    bootstrap.ensureOrg(orgId);

    String marketingEmail = "mkt-" + System.nanoTime() + "@example.com";
    var marketing = users.create(marketingEmail, encoder.encode("password123"), "Marketer");
    users.addMember(orgId, marketing.id(), "manager");
    bootstrap.onMemberAdded(orgId, marketing.id(), "marketing_manager");

    String analystEmail = "an-" + System.nanoTime() + "@example.com";
    var analyst = users.create(analystEmail, encoder.encode("password123"), "Analyst");
    users.addMember(orgId, analyst.id(), "agent");
    bootstrap.onMemberAdded(orgId, analyst.id(), "analyst");

    String leadId = UUID.randomUUID().toString();
    jdbc.update(
        """
        INSERT INTO lo_leads (id, org_id, full_name, email, phone, source, stage, assigned_user_id)
        VALUES (?, ?, 'Hidden Lead', 'hid@example.com', '8888888888', 'landing_page', 'new', ?)
        """,
        leadId,
        orgId,
        analyst.id());

    String marketingToken = login(marketingEmail);
    mvc.perform(get("/api/v1/orgs/" + orgId + "/leads").header("Authorization", "Bearer " + marketingToken))
        .andExpect(status().isForbidden());
    mvc.perform(
            get("/api/v1/orgs/" + orgId + "/campaigns").header("Authorization", "Bearer " + marketingToken))
        .andExpect(status().isOk());

    String analystToken = login(analystEmail);
    mvc.perform(get("/api/v1/orgs/" + orgId + "/leads").header("Authorization", "Bearer " + analystToken))
        .andExpect(status().isForbidden());
    mvc.perform(
            put("/api/v1/orgs/" + orgId + "/leads/" + leadId)
                .header("Authorization", "Bearer " + analystToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"stage\":\"contacted\"}"))
        .andExpect(status().isForbidden());
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/billing/checkout")
                .header("Authorization", "Bearer " + analystToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"planCode\":\"growth\"}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void leadExportWaitsForApprovalWhenPolicyEnabled() throws Exception {
    JsonNode owner = register("appr-owner");
    String token = owner.path("token").asText();
    String orgId = owner.path("organizations").path(0).path("orgId").asText();
    bootstrap.ensureOrg(orgId);
    jdbc.update(
        "INSERT INTO lo_approval_policies (org_id, action, enabled) VALUES (?, 'leads.export', TRUE)",
        orgId);

    mvc.perform(get("/api/v1/orgs/" + orgId + "/leads.csv").header("Authorization", "Bearer " + token))
        .andExpect(status().isConflict());

    String approvalId =
        jdbc.queryForObject(
            "SELECT id FROM lo_approval_requests WHERE org_id = ? AND action = 'leads.export'",
            String.class,
            orgId);
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/approvals/" + approvalId)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"decision\":\"approved\"}"))
        .andExpect(status().isOk());
    mvc.perform(get("/api/v1/orgs/" + orgId + "/leads.csv").header("Authorization", "Bearer " + token))
        .andExpect(status().isOk());
  }

  @Test
  void explicitlySharedUserSeesSharedLeadAndNotUnsharedLead() throws Exception {
    JsonNode owner = register("share-owner");
    String ownerToken = owner.path("token").asText();
    String orgId = owner.path("organizations").path(0).path("orgId").asText();
    bootstrap.ensureOrg(orgId);

    MvcResult roleResult =
        mvc.perform(
                post("/api/v1/orgs/" + orgId + "/roles")
                    .header("Authorization", "Bearer " + ownerToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"name":"Shared viewer","leadScope":"EXPLICITLY_SHARED","permissions":["organization.view","leads.view","leads.view_assigned"]}
                        """))
            .andExpect(status().isOk())
            .andReturn();
    String roleId = mapper.readTree(roleResult.getResponse().getContentAsString()).path("id").asText();

    String sharedEmail = "shared-" + System.nanoTime() + "@example.com";
    var viewer = users.create(sharedEmail, encoder.encode("password123"), "Shared Viewer");
    users.addMember(orgId, viewer.id(), "agent");
    bootstrap.onMemberAdded(orgId, viewer.id(), "agent");
    mvc.perform(
            put("/api/v1/orgs/" + orgId + "/rbac/members/" + viewer.id())
                .header("Authorization", "Bearer " + ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"roleId\":\"" + roleId + "\"}"))
        .andExpect(status().isOk());

    String sharedLeadId = UUID.randomUUID().toString();
    String unsharedLeadId = UUID.randomUUID().toString();
    jdbc.update(
        """
        INSERT INTO lo_leads (id, org_id, full_name, email, phone, source, stage)
        VALUES (?, ?, 'Shared Lead', 'shared@example.com', '9111111111', 'landing_page', 'new')
        """,
        sharedLeadId,
        orgId);
    jdbc.update(
        """
        INSERT INTO lo_leads (id, org_id, full_name, email, phone, source, stage)
        VALUES (?, ?, 'Private Lead', 'private@example.com', '9222222222', 'landing_page', 'new')
        """,
        unsharedLeadId,
        orgId);

    String viewerToken = login(sharedEmail);
    mvc.perform(get("/api/v1/orgs/" + orgId + "/leads").header("Authorization", "Bearer " + viewerToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(0));

    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/leads/" + sharedLeadId + "/shares")
                .header("Authorization", "Bearer " + ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"userId\":\"" + viewer.id() + "\"}"))
        .andExpect(status().isOk());

    mvc.perform(get("/api/v1/orgs/" + orgId + "/leads").header("Authorization", "Bearer " + viewerToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].id").value(sharedLeadId));
    mvc.perform(
            get("/api/v1/orgs/" + orgId + "/leads/" + sharedLeadId)
                .header("Authorization", "Bearer " + viewerToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.item.id").value(sharedLeadId));
    mvc.perform(
            get("/api/v1/orgs/" + orgId + "/leads/" + unsharedLeadId)
                .header("Authorization", "Bearer " + viewerToken))
        .andExpect(status().isForbidden());

    String teamLeadId = UUID.randomUUID().toString();
    jdbc.update(
        """
        INSERT INTO lo_leads (id, org_id, full_name, email, phone, source, stage, assigned_user_id)
        VALUES (?, ?, 'Team Lead', 'team@example.com', '9333333333', 'landing_page', 'new', ?)
        """,
        teamLeadId,
        orgId,
        viewer.id());
    mvc.perform(
            get("/api/v1/orgs/" + orgId + "/leads/" + teamLeadId)
                .header("Authorization", "Bearer " + viewerToken))
        .andExpect(status().isForbidden());

    MvcResult teamResult =
        mvc.perform(
                post("/api/v1/orgs/" + orgId + "/teams")
                    .header("Authorization", "Bearer " + ownerToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"name\":\"Share team\",\"memberIds\":[\"" + viewer.id() + "\"]}"))
            .andExpect(status().isOk())
            .andReturn();
    String teamId = mapper.readTree(teamResult.getResponse().getContentAsString()).path("id").asText();
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/leads/" + teamLeadId + "/shares")
                .header("Authorization", "Bearer " + ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"teamId\":\"" + teamId + "\"}"))
        .andExpect(status().isOk());
    mvc.perform(
            get("/api/v1/orgs/" + orgId + "/leads/" + teamLeadId)
                .header("Authorization", "Bearer " + viewerToken))
        .andExpect(status().isOk());

    String salesEmail = "sales-share-" + System.nanoTime() + "@example.com";
    var sales = users.create(salesEmail, encoder.encode("password123"), "Sales User");
    users.addMember(orgId, sales.id(), "agent");
    bootstrap.onMemberAdded(orgId, sales.id(), "agent");
    mvc.perform(
            post("/api/v1/orgs/" + orgId + "/leads/" + unsharedLeadId + "/shares")
                .header("Authorization", "Bearer " + ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"userId\":\"" + sales.id() + "\"}"))
        .andExpect(status().isOk());
    String salesToken = login(salesEmail);
    mvc.perform(
            get("/api/v1/orgs/" + orgId + "/leads/" + unsharedLeadId)
                .header("Authorization", "Bearer " + salesToken))
        .andExpect(status().isOk());
    mvc.perform(
            get("/api/v1/orgs/" + orgId + "/leads/" + sharedLeadId)
                .header("Authorization", "Bearer " + salesToken))
        .andExpect(status().isForbidden());
  }

  @Test
  void defaultRoleMatrixKeepsOwnerBillingAndDeniesAnalystWrites() {
    assertTrue(PermissionCatalog.defaultRolePermissions().get(RoleTemplates.OWNER).contains("billing.manage"));
    assertFalse(PermissionCatalog.defaultRolePermissions().get(RoleTemplates.ADMIN).contains("billing.manage"));
    assertFalse(PermissionCatalog.defaultRolePermissions().get(RoleTemplates.ANALYST).contains("leads.edit"));
    assertTrue(PermissionCatalog.defaultRolePermissions().get(RoleTemplates.SALES).contains("leads.view_assigned"));
    assertFalse(PermissionCatalog.defaultRolePermissions().get(RoleTemplates.MARKETING).contains("leads.view_all"));
    assertTrue(TotpRoundTrip());
  }

  private boolean TotpRoundTrip() {
    TotpService totp = new TotpService();
    String secret = totp.newSecret();
    return secret.length() >= 16;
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
    return mapper.readTree(result.getResponse().getContentAsString());
  }

  private String login(String email) throws Exception {
    MvcResult result =
        mvc.perform(
                post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + email + "\",\"password\":\"password123\"}"))
            .andExpect(status().isOk())
            .andReturn();
    return mapper.readTree(result.getResponse().getContentAsString()).path("token").asText();
  }
}
