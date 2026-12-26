package com.leadorbit.web;

import com.leadorbit.billing.QuotaService;
import com.leadorbit.email.EmailService;
import com.leadorbit.security.AuthorizationService;
import com.leadorbit.security.RbacBootstrap;
import com.leadorbit.security.RoleTemplates;
import com.leadorbit.store.AuthTokenStore;
import com.leadorbit.store.OrgInvitationStore;
import com.leadorbit.store.OrganizationStore;
import com.leadorbit.store.RbacStore;
import com.leadorbit.store.UserStore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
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

  public record BulkInvitationRequest(
      @NotEmpty @Size(max = 50) List<@Email String> emails,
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
  private final QuotaService quotas;

  public OrganizationManagementController(
      AuthorizationService authz,
      OrganizationStore organizations,
      OrgInvitationStore invitations,
      AuthTokenStore tokens,
      EmailService email,
      UserStore users,
      RbacStore rbac,
      RbacBootstrap bootstrap,
      QuotaService quotas) {
    this.authz = authz;
    this.organizations = organizations;
    this.invitations = invitations;
    this.tokens = tokens;
    this.email = email;
    this.users = users;
    this.rbac = rbac;
    this.bootstrap = bootstrap;
    this.quotas = quotas;
  }

  @Transactional
  @DeleteMapping("/api/v1/orgs/{orgId}")
  public Map<String, Object> deleteOrganization(
      @PathVariable String orgId, @Valid @RequestBody DeleteOrganizationRequest body) {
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
      @PathVariable String orgId, @Valid @RequestBody ProfileRequest body) {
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
    try {
      organizations.update(orgId, name, slug, logoUrl, businessType);
    } catch (DataIntegrityViolationException ex) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Organization slug is already in use");
    }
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

  @Transactional
  @PostMapping("/api/v1/orgs/{orgId}/invitations")
  public Map<String, Object> createInvitation(
      @PathVariable String orgId, @Valid @RequestBody InvitationRequest body) {
    var actor = authz.requirePermission(orgId, "users.invite");
    bootstrap.ensureOrg(orgId);
    var role = invitableRole(orgId, actor, body.role());
    return createPendingInvitation(orgId, actor.userId(), body.email(), role);
  }

  @PostMapping("/api/v1/orgs/{orgId}/invitations/bulk")
  public Map<String, Object> createBulkInvitations(
      @PathVariable String orgId, @Valid @RequestBody BulkInvitationRequest body) {
    var actor = authz.requirePermission(orgId, "users.invite");
    if (body.emails() == null || body.emails().isEmpty() || body.emails().size() > 50) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Provide between 1 and 50 email addresses");
    }
    bootstrap.ensureOrg(orgId);
    var role = invitableRole(orgId, actor, body.role());
    List<Map<String, Object>> items = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    for (String rawEmail : body.emails()) {
      String normalized = rawEmail == null ? "" : rawEmail.trim().toLowerCase();
      if (!seen.add(normalized)) {
        items.add(Map.of("email", normalized, "status", "duplicate_in_request"));
        continue;
      }
      try {
        items.add(createPendingInvitation(orgId, actor.userId(), normalized, role));
      } catch (ResponseStatusException ex) {
        Map<String, Object> failure = new LinkedHashMap<>();
        failure.put("email", normalized);
        failure.put("status", "not_invited");
        failure.put("reason", ex.getReason());
        items.add(failure);
      }
    }
    long invited = items.stream().filter(item -> "pending".equals(item.get("status"))).count();
    return Map.of("items", items, "invitedCount", invited, "requestedCount", body.emails().size());
  }

  @Transactional
  @PostMapping("/api/v1/orgs/{orgId}/invitations/{invitationId}/resend")
  public Map<String, Object> resendInvitation(
      @PathVariable String orgId, @PathVariable String invitationId) {
    var actor = authz.requirePermission(orgId, "users.invite");
    bootstrap.ensureOrg(orgId);
    var invitation = invitations.findResendable(orgId, invitationId)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Pending invitation not found"));
    invitableRole(orgId, actor, invitation.role());
    var existingUser = users.findByEmail(invitation.email());
    if (existingUser.isPresent() && users.isMember(orgId, existingUser.get().id())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "This user is already a member");
    }
    if ("expired".equals(invitation.status())) {
      if (invitations.hasPending(orgId, invitation.email())) {
        throw new ResponseStatusException(
            HttpStatus.CONFLICT, "An active invitation already exists for this email");
      }
      quotas.assertCanAddUser(orgId, invitations.pendingCount(orgId));
    }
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

  @Transactional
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

  private RbacStore.RoleRow invitableRole(String orgId, com.leadorbit.security.AccessContext actor, String requestedRole) {
    String roleCode = RoleTemplates.fromLegacyRole(requestedRole);
    if (!RoleTemplates.SYSTEM_CODES.contains(roleCode) || RoleTemplates.OWNER.equals(roleCode)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a supported non-owner organization role");
    }
    var role = rbac.findRoleByCode(orgId, roleCode)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Role is not available"));
    authz.assertCanGrant(actor, rbac.permissionsForRole(role.id()));
    return role;
  }

  private Map<String, Object> createPendingInvitation(
      String orgId, String actorId, String rawEmail, RbacStore.RoleRow role) {
    String emailAddress = rawEmail.trim().toLowerCase();
    if (!emailAddress.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a valid email address");
    }
    var existing = users.findByEmail(emailAddress);
    if (existing.isPresent() && users.isMember(orgId, existing.get().id())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "This user is already a member");
    }
    if (invitations.hasPending(orgId, emailAddress)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "An active invitation already exists for this email");
    }
    quotas.assertCanAddUser(orgId, invitations.pendingCount(orgId));

    Instant expiresAt = Instant.now().plus(7, ChronoUnit.DAYS);
    String rawToken = tokens.issue(actorId, "invite", expiresAt, orgId, role.code(), emailAddress);
    try {
      invitations.create(orgId, actorId, emailAddress, role.code(), AuthTokenStore.hash(rawToken), expiresAt);
    } catch (DataIntegrityViolationException ex) {
      tokens.revokeHash(AuthTokenStore.hash(rawToken), "invite");
      throw new ResponseStatusException(HttpStatus.CONFLICT, "An active invitation already exists for this email");
    }
    String acceptUrl = email.frontendUrl() + "/accept-invite?token=" + rawToken;
    var delivery = email.sendInvite(emailAddress, organizationName(orgId), role.name(), acceptUrl);
    users.audit(orgId, actorId, "org.invite_pending", emailAddress + " as " + role.code());

    Map<String, Object> result = new LinkedHashMap<>();
    result.put("ok", true);
    result.put("status", "pending");
    result.put("email", emailAddress);
    result.put("role", role.code());
    result.put("expiresAt", expiresAt.toString());
    result.put("delivered", delivery.sent());
    result.put("provider", delivery.provider());
    if (!delivery.sent()) {
      result.put("deliveryError", delivery.error());
      result.put("acceptUrl", acceptUrl);
    }
    return result;
  }

  private String organizationName(String orgId) {
    return organizations.find(orgId).map(row -> String.valueOf(row.get("name"))).orElse("your organization");
  }
}
