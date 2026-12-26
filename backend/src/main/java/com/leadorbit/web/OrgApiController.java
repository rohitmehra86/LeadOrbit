package com.leadorbit.web;

import com.leadorbit.billing.QuotaService;
import com.leadorbit.email.EmailService;
import com.leadorbit.security.AuthorizationService;
import com.leadorbit.security.MfaPolicyService;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.security.RbacBootstrap;
import com.leadorbit.security.RoleTemplates;
import com.leadorbit.security.UserPrincipal;
import com.leadorbit.store.AuthTokenStore;
import com.leadorbit.store.BillingStore;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.MetaConnectionStore;
import com.leadorbit.store.OrgInvitationStore;
import com.leadorbit.store.OrganizationStore;
import com.leadorbit.store.PropertyStore;
import com.leadorbit.store.RbacStore;
import com.leadorbit.store.UserStore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Validated
public class OrgApiController {

  public record CreateOrgRequest(@NotBlank @Size(min = 2, max = 120) String name) {}

  public record InviteMemberRequest(
      @Email @NotBlank @Size(max = 254) String email, @NotBlank @Size(min = 2, max = 64) String role) {}

  private final OrgAccessService access;
  private final AuthorizationService authz;
  private final RbacBootstrap rbac;
  private final RbacStore rbacStore;
  private final UserStore users;
  private final OrganizationStore organizations;
  private final OrgInvitationStore invitations;
  private final MfaPolicyService mfaPolicy;
  private final LeadStore leads;
  private final PropertyStore properties;
  private final MetaConnectionStore connections;
  private final AuthTokenStore tokens;
  private final EmailService email;
  private final QuotaService quotas;
  private final BillingStore billing;

  public OrgApiController(
      OrgAccessService access,
      AuthorizationService authz,
      RbacBootstrap rbac,
      RbacStore rbacStore,
      UserStore users,
      OrganizationStore organizations,
      OrgInvitationStore invitations,
      MfaPolicyService mfaPolicy,
      LeadStore leads,
      PropertyStore properties,
      MetaConnectionStore connections,
      AuthTokenStore tokens,
      EmailService email,
      QuotaService quotas,
      BillingStore billing) {
    this.access = access;
    this.authz = authz;
    this.rbac = rbac;
    this.rbacStore = rbacStore;
    this.users = users;
    this.organizations = organizations;
    this.invitations = invitations;
    this.mfaPolicy = mfaPolicy;
    this.leads = leads;
    this.properties = properties;
    this.connections = connections;
    this.tokens = tokens;
    this.email = email;
    this.quotas = quotas;
    this.billing = billing;
  }

  @Transactional
  @PostMapping("/api/v1/orgs")
  public Map<String, Object> createOrg(@Valid @RequestBody CreateOrgRequest body) {
    UserPrincipal principal = access.requireUser();
    if (!"legacy-local".equals(principal.id())) {
      if (users.isDeactivated(principal.id())) {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is deactivated");
      }
      mfaPolicy.enforce(principal.id());
    }
    String trimmedName = body.name().trim();
    String orgId = users.createOrg(trimmedName);
    users.addMember(orgId, principal.id(), "owner");
    rbac.onOrgCreated(orgId, principal.id());
    billing.ensureTrial(orgId);
    users.audit(orgId, principal.id(), "org.create", trimmedName);
    return Map.of("id", orgId, "name", trimmedName, "role", "owner");
  }

  @GetMapping("/api/v1/orgs/{orgId}/dashboard")
  public Map<String, Object> dashboard(@PathVariable String orgId) {
    var ctx = authz.requirePermission(orgId, "organization.view");
    rbac.ensureOrg(orgId);
    var visibleLeads = ctx.has("leads.view") ? authz.visibleLeads(orgId) : java.util.List.<com.leadorbit.store.LeadStore.Lead>of();
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("leadCount", visibleLeads.size());
    out.put("campaignCount", ctx.has("ads.view") ? leads.countLaunchPlans(orgId) : 0);
    out.put("propertyCount", properties.list(orgId).size());
    out.put("meta", connections.toPublic(orgId));
    out.put(
        "recentCampaigns",
        ctx.has("ads.view") ? leads.listLaunchPlans(orgId).stream().limit(10).toList() : java.util.List.of());
    out.put(
        "recentLeads",
        visibleLeads.stream().limit(8).map(lead -> authz.presentLead(ctx, lead)).toList());
    out.put("pipeline", leads.pipelineCounts(orgId));
    return out;
  }

  @GetMapping("/api/v1/orgs/{orgId}/members")
  public Map<String, Object> members(@PathVariable String orgId) {
    authz.requirePermission(orgId, "users.view");
    var items =
        users.listOrgMembers(orgId).stream()
            .map(
                u ->
                    Map.of(
                        "id",
                        u.id(),
                        "email",
                        u.email(),
                        "fullName",
                        u.fullName(),
                        "role",
                        users.roleInOrg(orgId, u.id()).orElse("agent")))
            .toList();
    return Map.of("items", items);
  }

  @Transactional
  @PostMapping("/api/v1/orgs/{orgId}/members")
  public Map<String, Object> invite(
      @PathVariable String orgId, @Valid @RequestBody InviteMemberRequest body) {
    var actor = authz.requirePermission(orgId, "users.invite");
    rbac.ensureOrg(orgId);
    String roleCode = RoleTemplates.fromLegacyRole(body.role());
    if (!RoleTemplates.SYSTEM_CODES.contains(roleCode) || RoleTemplates.OWNER.equals(roleCode)) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "Choose a supported non-owner organization role");
    }
    var role =
        rbacStore
            .findRoleByCode(orgId, roleCode)
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Role is not available"));
    authz.assertCanGrant(actor, rbacStore.permissionsForRole(role.id()));

    String emailAddr = body.email().trim().toLowerCase();
    var existing = users.findByEmail(emailAddr);
    if (existing.isPresent() && users.isMember(orgId, existing.get().id())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Already a member");
    }
    if (invitations.hasPending(orgId, emailAddr)) {
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "An active invitation already exists for this email");
    }
    quotas.assertCanAddUser(orgId, invitations.pendingCount(orgId));

    Instant expiresAt = Instant.now().plus(7, ChronoUnit.DAYS);
    String inviteRaw =
        tokens.issue(
            actor.userId(), "invite", expiresAt, orgId, role.code(), emailAddr);
    invitations.create(
        orgId,
        actor.userId(),
        emailAddr,
        role.code(),
        AuthTokenStore.hash(inviteRaw),
        expiresAt);
    String orgName =
        organizations
            .find(orgId)
            .map(row -> String.valueOf(row.get("name")))
            .orElse("LeadOrbit organization");
    String acceptUrl = email.frontendUrl() + "/accept-invite?token=" + inviteRaw;
    var send = email.sendInvite(emailAddr, orgName, role.name(), acceptUrl);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("emailConfigured", email.configured());
    out.put("ok", true);
    out.put("status", "invited");
    out.put("role", role.code());
    out.put("expiresAt", expiresAt.toString());
    out.put("delivered", send.sent());
    out.put("provider", send.provider());
    if (!send.sent()) {
      out.put("deliveryError", send.error());
      out.put("acceptUrl", acceptUrl);
      out.put(
          "note",
          "Invite email not delivered — configure RESEND_API_KEY or share acceptUrl manually");
    }
    users.audit(orgId, actor.userId(), "org.invite_pending", emailAddr + " as " + role.code());
    return out;
  }

  @GetMapping("/api/v1/orgs/{orgId}/settings")
  public Map<String, Object> settings(@PathVariable String orgId) {
    access.requireMembership(orgId);
    String role = users.roleInOrg(orgId, access.requireUser().id()).orElse("agent");
    return Map.of(
        "orgId",
        orgId,
        "role",
        role,
        "meta",
        connections.toPublic(orgId),
        "memberships",
        users.listMemberships(access.requireUser().id()));
  }
}
