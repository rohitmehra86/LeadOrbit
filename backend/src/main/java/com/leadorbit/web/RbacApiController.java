package com.leadorbit.web;

import com.leadorbit.security.AuthorizationService;
import com.leadorbit.security.DataScope;
import com.leadorbit.security.PermissionCatalog;
import com.leadorbit.security.RbacBootstrap;
import com.leadorbit.security.RoleTemplates;
import com.leadorbit.store.RbacStore;
import com.leadorbit.store.UserStore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Validated
public class RbacApiController {

  public record RoleWriteRequest(
      @NotBlank String name,
      String description,
      String leadScope,
      String adAccountScope,
      Boolean analystRecordAccess,
      List<String> permissions) {}

  public record MemberPatchRequest(String roleId, String status) {}

  public record TeamWriteRequest(@NotBlank String name, List<String> memberIds, String managerUserId) {}

  public record ApprovalDecisionRequest(@NotBlank String decision, String note) {}

  public record SupportGrantRequest(@NotBlank String supportUserId, String reason, Integer hours) {}

  public record ApprovalPolicyRequest(@NotBlank String action, boolean enabled, Integer threshold) {}

  public record TransferRequest(@NotBlank String newOwnerUserId) {}

  private final AuthorizationService authz;
  private final RbacStore rbac;
  private final RbacBootstrap bootstrap;
  private final UserStore users;
  private final com.leadorbit.security.MfaPolicyService mfaPolicy;

  public RbacApiController(
      AuthorizationService authz,
      RbacStore rbac,
      RbacBootstrap bootstrap,
      UserStore users,
      com.leadorbit.security.MfaPolicyService mfaPolicy) {
    this.authz = authz;
    this.rbac = rbac;
    this.bootstrap = bootstrap;
    this.users = users;
    this.mfaPolicy = mfaPolicy;
  }

  @GetMapping("/api/v1/orgs/{orgId}/access")
  public Map<String, Object> access(@PathVariable String orgId) {
    bootstrap.ensureOrg(orgId);
    return authz.sessionPayload(orgId);
  }

  @GetMapping("/api/v1/orgs/{orgId}/permissions")
  public Map<String, Object> permissions(@PathVariable String orgId) {
    authz.requirePermission(orgId, "permissions.view");
    return Map.of(
        "items",
        PermissionCatalog.all().stream()
            .map(
                p ->
                    Map.of(
                        "code",
                        p.code(),
                        "module",
                        p.module(),
                        "label",
                        p.label(),
                        "sensitive",
                        p.sensitive()))
            .toList());
  }

  @GetMapping("/api/v1/orgs/{orgId}/roles")
  public Map<String, Object> roles(@PathVariable String orgId) {
    bootstrap.ensureOrg(orgId);
    authz.requirePermission(orgId, "roles.view");
    return Map.of(
        "items",
        rbac.listRoles(orgId).stream()
            .map(
                r -> {
                  Map<String, Object> row = new LinkedHashMap<>();
                  row.put("id", r.id());
                  row.put("code", r.code());
                  row.put("name", r.name());
                  row.put("systemRole", r.systemRole());
                  row.put("leadScope", r.leadScope().name());
                  row.put("adAccountScope", r.adScope().name());
                  row.put("analystRecordAccess", r.analystRecordAccess());
                  row.put("permissions", rbac.permissionsForRole(r.id()));
                  return row;
                })
            .toList());
  }

  @PostMapping("/api/v1/orgs/{orgId}/roles")
  public Map<String, Object> createRole(
      @PathVariable String orgId, @Valid @RequestBody RoleWriteRequest body) {
    var actor = authz.requirePermission(orgId, "roles.create");
    Set<String> perms = new LinkedHashSet<>(body.permissions() == null ? List.of() : body.permissions());
    authz.assertCanGrant(actor, perms);
    String id =
        rbac.createCustomRole(
            orgId,
            body.name(),
            body.description(),
            DataScope.parse(body.leadScope() == null ? "ASSIGNED_ONLY" : body.leadScope()),
            DataScope.parse(body.adAccountScope() == null ? "ASSIGNED_ONLY" : body.adAccountScope()));
    rbac.replaceRolePermissions(id, perms);
    rbac.audit(orgId, actor.userId(), "roles.create", "role", id, body.name());
    authz.invalidateOrg(orgId);
    return Map.of("id", id);
  }

  @PutMapping("/api/v1/orgs/{orgId}/roles/{roleId}")
  public Map<String, Object> updateRole(
      @PathVariable String orgId,
      @PathVariable String roleId,
      @Valid @RequestBody RoleWriteRequest body) {
    var actor = authz.requirePermission(orgId, "roles.edit");
    var role =
        rbac.findRole(orgId, roleId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Role not found"));
    if (RoleTemplates.OWNER.equals(role.code())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Owner role cannot be edited");
    }
    Set<String> perms = new LinkedHashSet<>(body.permissions() == null ? List.of() : body.permissions());
    authz.assertCanGrant(actor, perms);
    rbac.updateRole(
        orgId,
        roleId,
        body.name(),
        DataScope.parse(body.leadScope() == null ? role.leadScope().name() : body.leadScope()),
        DataScope.parse(body.adAccountScope() == null ? role.adScope().name() : body.adAccountScope()),
        Boolean.TRUE.equals(body.analystRecordAccess()));
    rbac.replaceRolePermissions(roleId, perms);
    rbac.audit(orgId, actor.userId(), "roles.edit", "role", roleId, body.name());
    authz.invalidateOrg(orgId);
    return Map.of("ok", true);
  }

  @PostMapping("/api/v1/orgs/{orgId}/roles/{roleId}/duplicate")
  public Map<String, Object> duplicateRole(@PathVariable String orgId, @PathVariable String roleId) {
    var actor = authz.requirePermission(orgId, "roles.create");
    var role =
        rbac.findRole(orgId, roleId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Role not found"));
    Set<String> perms = rbac.permissionsForRole(roleId);
    authz.assertCanGrant(actor, perms);
    String id =
        rbac.createCustomRole(
            orgId, role.name() + " copy", role.description(), role.leadScope(), role.adScope());
    rbac.replaceRolePermissions(id, perms);
    rbac.audit(orgId, actor.userId(), "roles.duplicate", "role", id, role.name());
    return Map.of("id", id);
  }

  @DeleteMapping("/api/v1/orgs/{orgId}/roles/{roleId}")
  public Map<String, Object> deleteRole(@PathVariable String orgId, @PathVariable String roleId) {
    var actor = authz.requirePermission(orgId, "roles.delete");
    var role =
        rbac.findRole(orgId, roleId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Role not found"));
    if (role.systemRole()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "System roles cannot be deleted");
    }
    if (rbac.countMembersWithRole(orgId, roleId) > 0) {
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "Reassign members before deleting this role");
    }
    rbac.softDeleteRole(orgId, roleId);
    rbac.audit(orgId, actor.userId(), "roles.delete", "role", roleId, role.name());
    authz.invalidateOrg(orgId);
    return Map.of("ok", true);
  }

  @GetMapping("/api/v1/orgs/{orgId}/rbac/members")
  public Map<String, Object> members(@PathVariable String orgId) {
    bootstrap.ensureOrg(orgId);
    authz.requirePermission(orgId, "users.view");
    return Map.of(
        "items",
        rbac.listMembers(orgId).stream()
            .map(
                m -> {
                  Map<String, Object> row = new LinkedHashMap<>();
                  row.put("id", m.userId());
                  row.put("email", m.email());
                  row.put("fullName", m.fullName());
                  row.put("role", m.legacyRole());
                  row.put("roleId", m.roleId());
                  row.put("roleCode", m.roleCode());
                  row.put("roleName", m.roleName());
                  row.put("status", m.status());
                  row.put("leadScope", m.leadScope().name());
                  row.put("lastLoginAt", m.lastLoginAt() == null ? null : m.lastLoginAt().toString());
                  row.put("createdAt", m.createdAt() == null ? null : m.createdAt().toString());
                  row.put("teamIds", rbac.teamIds(orgId, m.userId()));
                  return row;
                })
            .toList());
  }

  @Transactional
  @PutMapping("/api/v1/orgs/{orgId}/rbac/members/{userId}")
  public Map<String, Object> patchMember(
      @PathVariable String orgId,
      @PathVariable String userId,
      @RequestBody MemberPatchRequest body) {
    var actor =
        body.roleId() != null
            ? authz.requirePermission(orgId, "users.assign_roles")
            : authz.requireMembership(orgId);
    bootstrap.ensureOrg(orgId);
    if (!users.isMember(orgId, userId)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Member not found");
    }
    if (actor.userId().equals(userId) && body.roleId() != null) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot change your own role");
    }
    String current =
        rbac.memberRoleId(orgId, userId)
            .flatMap(id -> rbac.findRole(orgId, id))
            .map(RbacStore.RoleRow::code)
            .orElseGet(
                () -> users.roleInOrg(orgId, userId).map(RoleTemplates::fromLegacyRole).orElse(""));
    if (body.roleId() != null) {
      authz.enforceApproval(actor, "users.assign_roles", "user", userId, body.roleId());
      var role =
          rbac.findRole(orgId, body.roleId())
              .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Role not found"));
      authz.assertCanGrant(actor, rbac.permissionsForRole(role.id()));
      if (RoleTemplates.OWNER.equals(role.code()) && !actor.owner()) {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an owner can assign owner");
      }
      if (RoleTemplates.OWNER.equals(current) && !actor.owner()) {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an owner can modify an owner");
      }
      if (RoleTemplates.OWNER.equals(current) && !RoleTemplates.OWNER.equals(role.code())) {
        if (rbac.ownerCount(orgId) <= 1) {
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot remove the last owner");
        }
      }
      rbac.assignMemberRole(orgId, userId, role.id());
      rbac.audit(orgId, actor.userId(), "users.assign_roles", "user", userId, role.code());
      current = role.code();
    }
    if (body.status() != null) {
      String status = body.status().trim().toLowerCase();
      if (!Set.of("active", "deactivated").contains(status)) {
        throw new ResponseStatusException(
            HttpStatus.BAD_REQUEST, "status must be active or deactivated");
      }
      if ("deactivated".equals(status)) {
        authz.requirePermission(orgId, "users.deactivate");
        if (RoleTemplates.OWNER.equals(current)) {
          if (!actor.owner()) {
            throw new ResponseStatusException(
                HttpStatus.FORBIDDEN, "Only an owner can deactivate an owner");
          }
          if (rbac.ownerCount(orgId) <= 1) {
            throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST, "Cannot deactivate the last owner");
          }
        }
        rbac.clearTeamManagerForUser(orgId, userId);
      } else {
        authz.requirePermission(orgId, "users.reactivate");
      }
      rbac.setMembershipStatus(orgId, userId, status);
      rbac.audit(orgId, actor.userId(), "users.status", "user", userId, status);
    }
    authz.invalidate(orgId, userId);
    return Map.of("ok", true);
  }

  @Transactional
  @DeleteMapping("/api/v1/orgs/{orgId}/rbac/members/{userId}")
  public Map<String, Object> removeMember(@PathVariable String orgId, @PathVariable String userId) {
    var actor = authz.requirePermission(orgId, "users.remove");
    bootstrap.ensureOrg(orgId);
    if (!users.isMember(orgId, userId)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Member not found");
    }
    String current =
        rbac.memberRoleId(orgId, userId)
            .flatMap(id -> rbac.findRole(orgId, id))
            .map(RbacStore.RoleRow::code)
            .orElseGet(
                () -> users.roleInOrg(orgId, userId).map(RoleTemplates::fromLegacyRole).orElse(""));
    if (RoleTemplates.OWNER.equals(current)) {
      if (!actor.owner()) {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an owner can remove an owner");
      }
      if (rbac.ownerCount(orgId) <= 1) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot remove the last owner");
      }
    }
    rbac.removeMember(orgId, userId);
    rbac.audit(orgId, actor.userId(), "users.remove", "user", userId, "membership removed");
    authz.invalidate(orgId, userId);
    return Map.of("ok", true);
  }

  @Transactional
  @PostMapping("/api/v1/orgs/{orgId}/ownership/transfer")
  public Map<String, Object> transfer(
      @PathVariable String orgId, @Valid @RequestBody TransferRequest body) {
    var actor = authz.requirePermission(orgId, "organization.transfer_ownership");
    bootstrap.ensureOrg(orgId);
    if (!actor.owner()) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only an owner can transfer ownership");
    }
    if (actor.userId().equals(body.newOwnerUserId())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot transfer ownership to yourself");
    }
    authz.enforceApproval(
        actor, "organization.transfer_ownership", "user", body.newOwnerUserId(), "");
    if (!users.isActiveMember(orgId, body.newOwnerUserId())
        || users.isDeactivated(body.newOwnerUserId())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "New owner must be an active member");
    }
    var ownerRole = rbac.findRoleByCode(orgId, RoleTemplates.OWNER).orElseThrow();
    var adminRole = rbac.findRoleByCode(orgId, RoleTemplates.ADMIN).orElseThrow();
    rbac.assignMemberRole(orgId, body.newOwnerUserId(), ownerRole.id());
    rbac.assignMemberRole(orgId, actor.userId(), adminRole.id());
    rbac.audit(
        orgId, actor.userId(), "organization.transfer_ownership", "user", body.newOwnerUserId(), "");
    authz.invalidateOrg(orgId);
    return Map.of("ok", true);
  }

  @GetMapping("/api/v1/orgs/{orgId}/teams")
  public Map<String, Object> teams(@PathVariable String orgId) {
    authz.requirePermission(orgId, "teams.view");
    return Map.of("items", rbac.listTeams(orgId));
  }

  @Transactional
  @PostMapping("/api/v1/orgs/{orgId}/teams")
  public Map<String, Object> createTeam(
      @PathVariable String orgId, @Valid @RequestBody TeamWriteRequest body) {
    var actor = authz.requirePermission(orgId, "teams.create");
    List<String> members = body.memberIds() == null
        ? new ArrayList<>()
        : new ArrayList<>(new LinkedHashSet<>(body.memberIds()));
    String managerId = normalizeManager(body.managerUserId());
    if (body.memberIds() != null && members.size() != body.memberIds().size()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Duplicate team members are not allowed");
    }
    if (!members.isEmpty() || managerId != null) {
      authz.requirePermission(orgId, "teams.assign_members");
    }
    if (managerId != null && !members.contains(managerId)) {
      members.add(managerId);
    }
    validateTeamMembers(orgId, members);
    String id = rbac.createTeam(orgId, body.name());
    if (!members.isEmpty()) {
      rbac.setTeamMembers(orgId, id, members);
    }
    rbac.setTeamManager(orgId, id, managerId);
    rbac.audit(orgId, actor.userId(), "teams.create", "team", id, body.name());
    authz.invalidateOrg(orgId);
    return Map.of("id", id);
  }

  @Transactional
  @PutMapping("/api/v1/orgs/{orgId}/teams/{teamId}")
  public Map<String, Object> updateTeam(
      @PathVariable String orgId,
      @PathVariable String teamId,
      @Valid @RequestBody TeamWriteRequest body) {
    var actor = authz.requirePermission(orgId, "teams.edit");
    Map<String, Object> current = rbac.listTeams(orgId).stream()
        .filter(team -> teamId.equals(team.get("id")))
        .findFirst()
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Team not found"));

    if (body.memberIds() != null || body.managerUserId() != null) {
      authz.requirePermission(orgId, "teams.assign_members");
      @SuppressWarnings("unchecked")
      List<String> existingMembers = (List<String>) current.get("memberIds");
      List<String> members = body.memberIds() == null
          ? new ArrayList<>(existingMembers)
          : new ArrayList<>(new LinkedHashSet<>(body.memberIds()));
      if (body.memberIds() != null && members.size() != body.memberIds().size()) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Duplicate team members are not allowed");
      }

      String currentManager = (String) current.get("managerUserId");
      String managerId = body.managerUserId() == null
          ? currentManager
          : normalizeManager(body.managerUserId());
      // A requested manager must be in the team; an existing manager is cleared if removed.
      if (managerId != null && !members.contains(managerId)) {
        if (body.managerUserId() != null) {
          members.add(managerId);
        } else {
          managerId = null;
        }
      }
      validateTeamMembers(orgId, members);
      rbac.setTeamMembers(orgId, teamId, members);
      rbac.setTeamManager(orgId, teamId, managerId);
    }

    rbac.renameTeam(orgId, teamId, body.name());
    rbac.audit(orgId, actor.userId(), "teams.edit", "team", teamId, body.name());
    authz.invalidateOrg(orgId);
    return Map.of("ok", true);
  }

  private String normalizeManager(String managerUserId) {
    return managerUserId == null || managerUserId.isBlank() ? null : managerUserId.trim();
  }

  private void validateTeamMembers(String orgId, List<String> memberIds) {
    for (String userId : memberIds) {
      if (userId == null || userId.isBlank() || !users.isActiveMember(orgId, userId)) {
        throw new ResponseStatusException(
            HttpStatus.BAD_REQUEST, "Team members must be active members of this organization");
      }
    }
  }

  @Transactional
  @DeleteMapping("/api/v1/orgs/{orgId}/teams/{teamId}")
  public Map<String, Object> deleteTeam(@PathVariable String orgId, @PathVariable String teamId) {
    var actor = authz.requirePermission(orgId, "teams.delete");
    if (!rbac.deleteTeam(orgId, teamId)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Team not found");
    }
    rbac.audit(orgId, actor.userId(), "teams.delete", "team", teamId, "");
    authz.invalidateOrg(orgId);
    return Map.of("ok", true);
  }

  public record MfaPolicyRequest(@NotBlank String mfaPolicy) {}

  @GetMapping("/api/v1/orgs/{orgId}/security/mfa-policy")
  public Map<String, Object> mfaPolicy(@PathVariable String orgId) {
    authz.requirePermission(orgId, "organization.security.manage");
    return Map.of("mfaPolicy", mfaPolicy.policyForOrg(orgId));
  }

  @PutMapping("/api/v1/orgs/{orgId}/security/mfa-policy")
  public Map<String, Object> saveMfaPolicy(
      @PathVariable String orgId, @Valid @RequestBody MfaPolicyRequest body) {
    var actor = authz.requirePermission(orgId, "organization.security.manage");
    mfaPolicy.savePolicy(orgId, body.mfaPolicy());
    authz.invalidateOrg(orgId);
    users.audit(orgId, actor.userId(), "auth.mfa_policy", body.mfaPolicy());
    return Map.of("ok", true, "mfaPolicy", mfaPolicy.policyForOrg(orgId));
  }

  @GetMapping("/api/v1/orgs/{orgId}/audit-logs")
  public Map<String, Object> auditLogs(@PathVariable String orgId) {
    authz.requirePermission(orgId, "organization.security.manage");
    return Map.of("items", rbac.listAudit(orgId, 200));
  }

  @GetMapping("/api/v1/orgs/{orgId}/approval-policies")
  public Map<String, Object> approvalPolicies(@PathVariable String orgId) {
    authz.requirePermission(orgId, "organization.security.manage");
    return Map.of("items", rbac.listApprovalPolicies(orgId));
  }

  @PutMapping("/api/v1/orgs/{orgId}/approval-policies")
  public Map<String, Object> saveApprovalPolicy(
      @PathVariable String orgId, @Valid @RequestBody ApprovalPolicyRequest body) {
    var actor = authz.requirePermission(orgId, "organization.security.manage");
    rbac.upsertApprovalPolicy(orgId, body.action(), body.enabled(), body.threshold());
    rbac.audit(orgId, actor.userId(), "approval.policy", "policy", body.action(), String.valueOf(body.enabled()));
    return Map.of("ok", true);
  }

  @GetMapping("/api/v1/orgs/{orgId}/approvals")
  public Map<String, Object> approvals(@PathVariable String orgId) {
    authz.requirePermission(orgId, "organization.security.manage");
    return Map.of("items", rbac.listApprovals(orgId));
  }

  @PostMapping("/api/v1/orgs/{orgId}/approvals/{approvalId}")
  public Map<String, Object> decide(
      @PathVariable String orgId,
      @PathVariable String approvalId,
      @Valid @RequestBody ApprovalDecisionRequest body) {
    var actor = authz.requirePermission(orgId, "organization.security.manage");
    String decision = body.decision().toLowerCase();
    if (!Set.of("approved", "rejected").contains(decision)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "decision must be approved or rejected");
    }
    rbac.decideApproval(orgId, approvalId, actor.userId(), decision, body.note());
    rbac.audit(orgId, actor.userId(), "approval." + decision, "approval", approvalId, body.note());
    return Map.of("ok", true);
  }

  @PostMapping("/api/v1/orgs/{orgId}/support-access")
  public Map<String, Object> grantSupport(
      @PathVariable String orgId, @Valid @RequestBody SupportGrantRequest body) {
    var actor = authz.requirePermission(orgId, "organization.security.manage");
    if (!rbac.isPlatformSupport(body.supportUserId())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "User is not platform support");
    }
    int hours = body.hours() == null ? 4 : Math.min(Math.max(body.hours(), 1), 24);
    String id =
        rbac.grantSupportAccess(
            orgId,
            body.supportUserId(),
            actor.userId(),
            Instant.now().plus(hours, ChronoUnit.HOURS),
            body.reason());
    rbac.audit(orgId, actor.userId(), "support.access_granted", "user", body.supportUserId(), id);
    return Map.of("id", id, "hours", hours);
  }
}
