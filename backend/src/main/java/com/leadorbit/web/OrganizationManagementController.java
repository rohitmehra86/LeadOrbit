package com.leadorbit.web;

import com.leadorbit.email.EmailService;
import com.leadorbit.security.AuthorizationService;
import com.leadorbit.security.RbacBootstrap;
import com.leadorbit.security.RoleTemplates;
import com.leadorbit.store.AuthTokenStore;
import com.leadorbit.store.OrgInvitationStore;
import com.leadorbit.store.OrganizationStore;
import com.leadorbit.store.RbacStore;
import com.leadorbit.store.UserStore;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Validated
public class OrganizationManagementController {
  public record ProfileRequest(
      @NotBlank @Size(min = 2, max = 120) String name,
      @Size(max = 80) String slug,
      @Size(max = 2048) String logoUrl,
      @Size(max = 64) String businessType) {}

  public record InvitationRequest(
      @Email @NotBlank @Size(max = 254) String email,
      @NotBlank @Size(max = 64) String role) {}

  public record DeleteOrganizationRequest(@NotBlank @Size(max = 120) String confirmation) {}

  private final AuthorizationService authz;
  private final OrganizationStore organizations;
  private final OrgInvitationStore invitations;
  private final AuthTokenStore tokens;
  private final EmailService email;
  private final UserStore users;
  private final RbacStore rbac;
  private final RbacBootstrap bootstrap;

  public OrganizationManagementController(
      AuthorizationService authz,
      OrganizationStore organizations,
      OrgInvitationStore invitations,
      AuthTokenStore tokens,
      EmailService email,
      UserStore users,
      RbacStore rbac,
      RbacBootstrap bootstrap) {
    this.authz = authz;
    this.organizations = organizations;
    this.invitations = invitations;
    this.tokens = tokens;
    this.email = email;
    this.users = users;
    this.rbac = rbac;
    this.bootstrap = bootstrap;
  }

  @DeleteMapping("/api/v1/orgs/{orgId}")
  public Map<String, Object> deleteOrganization(
      @PathVariable String orgId, @RequestBody DeleteOrganizationRequest body) {
    var actor = authz.requirePermission(orgId, "organization.delete");
    if (!actor.owner()) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the organization Owner can delete it");
    }
    String name = organizations.find(orgId)
        .map(row -> String.valueOf(row.get("name")))
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found"));
    if (!name.equals(body.confirmation().trim())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Organization name confirmation does not match");
    }
    if (!organizations.softDelete(orgId, actor.userId())) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found");
    }
    users.audit(orgId, actor.userId(), "organization.soft_deleted", name);
    authz.invalidateOrg(orgId);
    return Map.of("ok", true, "deleted", true, "retention", "soft_deleted");
  }

  @GetMapping("/api/v1/orgs/{orgId}/profile")
  public Map<String, Object> profile(@PathVariable String orgId) {
    authz.requirePermission(orgId, "organization.view");
    return organizations.find(orgId)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found"));
  }

  @PutMapping("/api/v1/orgs/{orgId}/profile")
  public Map<String, Object> updateProfile(
      @PathVariable String orgId, @RequestBody ProfileRequest body) {
    var actor = authz.requirePermission(orgId, "organization.settings.manage");
    String name = body.name().trim();
    String slug = body.slug() == null || body.slug().isBlank()
        ? organizations.slugify(name)
        : body.slug().trim().toLowerCase();
    if (!slug.matches("[a-z0-9]+(?:-[a-z0-9]+)*")) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Slug must contain lowercase letters, numbers, and hyphens");
    }
    if (organizations.slugInUse(slug, orgId)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Organization slug is already in use");
    }
    String logoUrl = body.logoUrl() == null || body.logoUrl().isBlank() ? null : body.logoUrl().trim();
    if (logoUrl != null) {
      try {
        URI uri = URI.create(logoUrl);
        if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
            || uri.getHost() == null) {
          throw new IllegalArgumentException("Invalid URL");
        }
      } catch (IllegalArgumentException ex) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Logo URL must be a valid HTTP or HTTPS URL");
      }
    }
    String businessType = body.businessType() == null || body.businessType().isBlank()
        ? null : body.businessType().trim();
    organizations.update(orgId, name, slug, logoUrl, businessType);
    users.audit(orgId, actor.userId(), "organization.profile.updated", name);
    return organizations.find(orgId).orElseThrow();
  }

  @GetMapping("/api/v1/orgs/{orgId}/invitations")
  public Map<String, Object> listInvitations(@PathVariable String orgId) {
    authz.requirePermission(orgId, "users.view");
    List<Map<String, Object>> items = invitations.list(orgId).stream().map(invitation -> {
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("id", invitation.id());
      row.put("email", invitation.email());
      row.put("role", invitation.role());
      row.put("status", invitation.status());
      row.put("expiresAt", invitation.expiresAt().toString());
      row.put("createdAt", invitation.createdAt().toString());
      return row;
    }).toList();
    return Map.of("items", items);
  }

  @PostMapping("/api/v1/orgs/{orgId}/invitations")
  public Map<String, Object> createInvitation(
      @PathVariable String orgId, @RequestBody InvitationRequest body) {
    var actor = authz.requirePermission(orgId, "users.invite");
    bootstrap.ensureOrg(orgId);

    String emailAddress = body.email().trim().toLowerCase();
    String roleCode = RoleTemplates.fromLegacyRole(body.role());
    if (!RoleTemplates.SYSTEM_CODES.contains(roleCode) || RoleTemplates.OWNER.equals(roleCode)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a supported non-owner organization role");
    }
    var role = rbac.findRoleByCode(orgId, roleCode)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Role is not available"));
    authz.assertCanGrant(actor, rbac.permissionsForRole(role.id()));

    var existing = users.findByEmail(emailAddress);
    if (existing.isPresent() && users.isMember(orgId, existing.get().id())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "This user is already a member");
    }
    if (invitations.hasPending(orgId, emailAddress)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "An active invitation already exists for this email");
    }

    Instant expiresAt = Instant.now().plus(7, ChronoUnit.DAYS);
    String rawToken = tokens.issue(actor.userId(), "invite", expiresAt, orgId, roleCode, emailAddress);
    invitations.create(orgId, actor.userId(), emailAddress, roleCode, AuthTokenStore.hash(rawToken), expiresAt);
    String acceptUrl = email.frontendUrl() + "/accept-invite?token=" + rawToken;
    var delivery = email.sendInvite(emailAddress, organizationName(orgId), role.name(), acceptUrl);

    users.audit(orgId, actor.userId(), "org.invite_pending", emailAddress + " as " + roleCode);
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("ok", true);
    result.put("status", "pending");
    result.put("email", emailAddress);
    result.put("role", roleCode);
    result.put("expiresAt", expiresAt.toString());
    result.put("delivered", delivery.sent());
    result.put("provider", delivery.provider());
    if (!delivery.sent()) {
      result.put("deliveryError", delivery.error());
      result.put("acceptUrl", acceptUrl);
    }
    return result;
  }

  @PostMapping("/api/v1/orgs/{orgId}/invitations/{invitationId}/resend")
  public Map<String, Object> resendInvitation(
      @PathVariable String orgId, @PathVariable String invitationId) {
    var actor = authz.requirePermission(orgId, "users.invite");
    var invitation = invitations.findResendable(orgId, invitationId)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Pending invitation not found"));
    Instant expiresAt = Instant.now().plus(7, ChronoUnit.DAYS);
    String rawToken = tokens.issue(actor.userId(), "invite", expiresAt, orgId, invitation.role(), invitation.email());
    String nextHash = AuthTokenStore.hash(rawToken);
    if (!invitations.replaceToken(orgId, invitationId, nextHash, expiresAt)) {
      tokens.revokeHash(nextHash, "invite");
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Invitation changed; reload and retry");
    }
    String acceptUrl = email.frontendUrl() + "/accept-invite?token=" + rawToken;
    var delivery = email.sendInvite(invitation.email(), organizationName(orgId), invitation.role(), acceptUrl);
    users.audit(orgId, actor.userId(), "org.invite_resent", invitation.email());
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("ok", true);
    result.put("delivered", delivery.sent());
    result.put("expiresAt", expiresAt.toString());
    if (!delivery.sent()) {
      result.put("deliveryError", delivery.error());
      result.put("acceptUrl", acceptUrl);
    }
    return result;
  }

  @DeleteMapping("/api/v1/orgs/{orgId}/invitations/{invitationId}")
  public Map<String, Object> revokeInvitation(
      @PathVariable String orgId, @PathVariable String invitationId) {
    var actor = authz.requirePermission(orgId, "users.invite");
    var invitation = invitations.findPending(orgId, invitationId)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Pending invitation not found"));
    invitations.revoke(orgId, invitationId);
    users.audit(orgId, actor.userId(), "org.invite_revoked", invitation.email());
    return Map.of("ok", true);
  }

  private String organizationName(String orgId) {
    return organizations.find(orgId).map(row -> String.valueOf(row.get("name"))).orElse("your organization");
  }
}
