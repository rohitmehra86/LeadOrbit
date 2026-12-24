package com.leadorbit.web;

import com.leadorbit.billing.QuotaService;
import com.leadorbit.email.EmailService;
import com.leadorbit.security.AuthorizationService;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.security.OrgRole;
import com.leadorbit.security.RbacBootstrap;
import com.leadorbit.security.RoleTemplates;
import com.leadorbit.security.UserPrincipal;
import com.leadorbit.store.AuthTokenStore;
import com.leadorbit.store.BillingStore;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.MetaConnectionStore;
import com.leadorbit.store.PropertyStore;
import com.leadorbit.store.UserStore;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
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
      @NotBlank String email, @NotBlank @Size(min = 2, max = 32) String role) {}

  private final OrgAccessService access;
  private final AuthorizationService authz;
  private final RbacBootstrap rbac;
  private final UserStore users;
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
      UserStore users,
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
    this.users = users;
    this.leads = leads;
    this.properties = properties;
    this.connections = connections;
    this.tokens = tokens;
    this.email = email;
    this.quotas = quotas;
    this.billing = billing;
  }

  @PostMapping("/api/v1/orgs")
  public Map<String, Object> createOrg(@RequestBody CreateOrgRequest body) {
    UserPrincipal principal = access.requireUser();
    String orgId = users.createOrg(body.name());
    users.addMember(orgId, principal.id(), "owner");
    rbac.onOrgCreated(orgId, principal.id());
    billing.ensureTrial(orgId);
    users.audit(orgId, principal.id(), "org.create", body.name());
    return Map.of("id", orgId, "name", body.name(), "role", "owner");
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

  @PostMapping("/api/v1/orgs/{orgId}/members")
  public Map<String, Object> invite(
      @PathVariable String orgId, @RequestBody InviteMemberRequest body) {
    String actorId = authz.requirePermission(orgId, "users.invite").userId();
    quotas.assertCanAddUser(orgId);
    String role = body.role().toLowerCase();
    if (!OrgRole.ASSIGNABLE.contains(role)
        && !RoleTemplates.SYSTEM_CODES.contains(RoleTemplates.fromLegacyRole(role))
        && !"manager".equals(role)) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST,
          "role must be admin, manager, agent, or a system role code");
    }
    String emailAddr = body.email().trim().toLowerCase();
    var existing = users.findByEmail(emailAddr);
    if (existing.isPresent() && users.isMember(orgId, existing.get().id())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Already a member");
    }

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("emailConfigured", email.configured());

    if (existing.isPresent()) {
      users.addMember(orgId, existing.get().id(), RoleTemplates.toLegacyRole(RoleTemplates.fromLegacyRole(role)));
      rbac.onMemberAdded(orgId, existing.get().id(), role);
      users.audit(orgId, actorId, "org.invite", existing.get().email() + " as " + role);
      out.put("ok", true);
      out.put("userId", existing.get().id());
      out.put("role", role);
      out.put("status", "added");
      return out;
    }

    // Pending invite for unregistered email — store token keyed to inviting user.
    String inviteRaw =
        tokens.issue(
            actorId,
            "invite",
            Instant.now().plus(7, ChronoUnit.DAYS),
            orgId,
            role,
            emailAddr);
    String acceptUrl = email.frontendUrl() + "/accept-invite?token=" + inviteRaw;
    var send = email.sendInvite(emailAddr, "LeadOrbit organization", role, acceptUrl);
    out.put("ok", true);
    out.put("status", "invited");
    out.put("role", role);
    out.put("delivered", send.sent());
    out.put("provider", send.provider());
    if (!send.sent()) {
      out.put("deliveryError", send.error());
      out.put("acceptUrl", acceptUrl);
      out.put(
          "note",
          "Invite email not delivered — configure RESEND_API_KEY or share acceptUrl manually");
    }
    users.audit(orgId, actorId, "org.invite_pending", emailAddr + " as " + role);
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
