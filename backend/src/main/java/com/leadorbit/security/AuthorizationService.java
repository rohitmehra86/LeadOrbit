package com.leadorbit.security;

import com.leadorbit.store.LeadStore;
import com.leadorbit.store.RbacStore;
import com.leadorbit.store.UserStore;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuthorizationService {

  private record CacheEntry(AccessContext ctx, long expiresAt) {}

  private final OrgAccessService access;
  private final UserStore users;
  private final RbacStore rbac;
  private final LeadStore leads;
  private final com.leadorbit.store.LeadShareStore shares;
  private final MfaPolicyService mfaPolicy;
  private final ConcurrentHashMap<String, CacheEntry> cache = new ConcurrentHashMap<>();

  public AuthorizationService(
      OrgAccessService access,
      UserStore users,
      RbacStore rbac,
      LeadStore leads,
      com.leadorbit.store.LeadShareStore shares,
      MfaPolicyService mfaPolicy) {
    this.access = access;
    this.users = users;
    this.rbac = rbac;
    this.leads = leads;
    this.shares = shares;
    this.mfaPolicy = mfaPolicy;
  }

  public void invalidate(String orgId, String userId) {
    cache.remove(orgId + ":" + userId);
  }

  public void invalidateOrg(String orgId) {
    cache.keySet().removeIf(k -> k.startsWith(orgId + ":"));
  }

  public AccessContext requireMembership(String orgId) {
    return context(orgId);
  }

  public AccessContext requirePermission(String orgId, String permission) {
    AccessContext ctx = context(orgId);
    if (!ctx.has(permission)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Insufficient permission");
    }
    return ctx;
  }

  public AccessContext requireAnyPermission(String orgId, String... permissions) {
    AccessContext ctx = context(orgId);
    for (String permission : permissions) {
      if (ctx.has(permission)) {
        return ctx;
      }
    }
    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Insufficient permission");
  }

  public boolean hasResourceAccess(String orgId, String resourceType, String resourceId) {
    if ("lead".equals(resourceType)) {
      return canAccessLead(orgId, resourceId);
    }
    if ("ad_account".equals(resourceType)) {
      return canAccessAdAccount(orgId, resourceId);
    }
    try {
      context(orgId);
      return true;
    } catch (ResponseStatusException e) {
      return false;
    }
  }

  /** Meta Connect and other bind-to-user actions must reject the legacy anonymous principal. */
  public AccessContext requireAuthenticatedPermission(String orgId, String permission) {
    UserPrincipal user = access.requireUser();
    if ("legacy-local".equals(user.id())) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
    }
    return requirePermission(orgId, permission);
  }

  public boolean hasPermission(String orgId, String permission) {
    try {
      return context(orgId).has(permission);
    } catch (ResponseStatusException e) {
      return false;
    }
  }

  public AccessContext context(String orgId) {
    return context(orgId, true);
  }

  private AccessContext context(String orgId, boolean enforceMfa) {
    UserPrincipal user = access.requireUser();
    if ("legacy-local".equals(user.id())) {
      return legacyOwner(orgId, user.id());
    }
    if (users.findById(user.id()).isEmpty()) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
    }
    ensureUserActive(user.id());
    if (!users.isOrgActive(orgId)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found");
    }
    if (enforceMfa) {
      mfaPolicy.enforce(user.id());
    }
    String key = orgId + ":" + user.id();
    CacheEntry cached = cache.get(key);
    long now = Instant.now().toEpochMilli();
    if (cached != null && cached.expiresAt() > now) {
      return cached.ctx();
    }
    AccessContext ctx = load(orgId, user.id());
    cache.put(key, new CacheEntry(ctx, now + 15_000));
    return ctx;
  }

  public boolean canAccessLead(String orgId, String leadId) {
    AccessContext ctx = context(orgId);
    if (!ctx.has("leads.view") && !ctx.has("analytics.view")) {
      return false;
    }
    return leads
        .findLead(orgId, leadId)
        .map(lead -> leadVisible(ctx, lead))
        .orElse(false);
  }

  public void requireLeadAccess(String orgId, String leadId) {
    if (!canAccessLead(orgId, leadId)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Lead is outside your data scope");
    }
  }

  public boolean canAccessAdAccount(String orgId, String adAccountId) {
    AccessContext ctx = context(orgId);
    if (!ctx.has("ad_accounts.view") && !ctx.has("ads.view")) {
      return false;
    }
    if (ctx.adAccountScope() == DataScope.ALL_ORGANIZATION || ctx.owner()) {
      return true;
    }
    if (ctx.assignedAdAccountIds().isEmpty()) {
      // Single connected Meta account: keep current org access until assignments exist.
      return true;
    }
    if (adAccountId == null || adAccountId.isBlank()) {
      return false;
    }
    return ctx.assignedAdAccountIds().contains(adAccountId)
        || ctx.assignedAdAccountIds().contains(normalizeAct(adAccountId));
  }

  public void requireConnectedAdAccount(String orgId, String adAccountId) {
    requireAdAccountAccess(orgId, adAccountId);
  }

  public void requireAdAccountAccess(String orgId, String adAccountId) {
    if (!canAccessAdAccount(orgId, adAccountId)) {
      throw new ResponseStatusException(
          HttpStatus.FORBIDDEN, "Advertising account is outside your assigned scope");
    }
  }

  public List<LeadStore.Lead> visibleLeads(String orgId) {
    AccessContext ctx = requirePermission(orgId, "leads.view");
    return leads.listLeads(orgId).stream().filter(lead -> leadVisible(ctx, lead)).toList();
  }

  public Map<String, Object> presentLead(AccessContext ctx, LeadStore.Lead lead) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("id", lead.id());
    row.put("orgId", lead.orgId());
    row.put("campaignId", lead.campaignId());
    row.put("pageId", lead.pageId());
    row.put("fullName", lead.fullName());
    row.put("source", lead.source());
    row.put("stage", lead.stage());
    row.put("assignedUserId", lead.assignedUserId());
    row.put("propertyId", lead.propertyId());
    row.put("notes", lead.notes());
    row.put("nextFollowUp", lead.nextFollowUp());
    row.put("createdAt", lead.createdAt());
    boolean mask = ctx.has("leads.mask_sensitive_fields") && !ctx.owner();
    row.put("email", field(ctx, "leads.view_email", lead.email(), mask));
    row.put("phone", field(ctx, "leads.view_phone", lead.phone(), mask));
    if (!ctx.has("leads.view_personal_details") || mask) {
      row.put("fullName", maskName(lead.fullName()));
    }
    return row;
  }

  public boolean leadVisible(AccessContext ctx, LeadStore.Lead lead) {
    if (ctx.supportAccess()) {
      return true;
    }
    if (RoleTemplates.ANALYST.equals(ctx.roleCode()) && !ctx.has("leads.view")) {
      return false;
    }
    if (ctx.has("leads.view_all") || ctx.leadScope() == DataScope.ALL_ORGANIZATION) {
      return ctx.has("leads.view");
    }
    if (shares.sharedWith(ctx.orgId(), lead.id(), ctx.userId(), ctx.teamIds())) {
      return ctx.has("leads.view");
    }
    String assigned = lead.assignedUserId();
    return switch (ctx.leadScope()) {
      case ALL_ORGANIZATION -> ctx.has("leads.view");
      case ASSIGNED_TEAM ->
          assigned != null
              && (assigned.equals(ctx.userId()) || ctx.teammateIds().contains(assigned));
      case ASSIGNED_ONLY -> assigned != null && assigned.equals(ctx.userId());
      case CREATED_BY_ME -> ctx.userId().equals(leads.createdBy(lead.orgId(), lead.id()).orElse(null));
      case EXPLICITLY_SHARED -> false;
    };
  }

  public void requireAssignable(AccessContext ctx, String assigneeUserId) {
    if (ctx.has("leads.view_all") || ctx.leadScope() == DataScope.ALL_ORGANIZATION) {
      return;
    }
    if (ctx.leadScope() == DataScope.ASSIGNED_TEAM
        && (assigneeUserId.equals(ctx.userId()) || ctx.teammateIds().contains(assigneeUserId))) {
      return;
    }
    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Assignee is outside your team scope");
  }

  public void enforceApproval(
      AccessContext ctx, String action, String resourceType, String resourceId, String payload) {
    if (!rbac.approvalRequired(ctx.orgId(), action)) {
      return;
    }
    if (rbac.consumeApproved(ctx.orgId(), ctx.userId(), action, resourceId)) {
      return;
    }
    String approvalId =
        rbac.createApproval(
            ctx.orgId(),
            ctx.userId(),
            action,
            resourceType,
            resourceId,
            payload,
            Instant.now().plusSeconds(86400));
    rbac.audit(ctx.orgId(), ctx.userId(), action + "_requested", "approval", approvalId, payload);
    throw new ResponseStatusException(HttpStatus.CONFLICT, "This action requires approval");
  }

  public void assertCanGrant(AccessContext actor, Set<String> requested) {
    for (String code : requested) {
      if (!PermissionCatalog.known(code)) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown permission");
      }
      if (!actor.has(code) && !actor.owner()) {
        throw new ResponseStatusException(
            HttpStatus.FORBIDDEN, "Cannot grant a permission you do not hold");
      }
    }
  }

  public Map<String, Object> sessionPayload(String orgId) {
    AccessContext ctx = context(orgId, false);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("mfaEnrollmentRequired", mfaPolicy.enrollmentRequired(ctx.userId()));
    out.put("orgId", ctx.orgId());
    out.put("userId", ctx.userId());
    out.put("roleCode", ctx.roleCode());
    out.put("roleName", ctx.roleName());
    out.put("legacyRole", ctx.legacyRole().name().toLowerCase());
    out.put("leadScope", ctx.leadScope().name());
    out.put("adAccountScope", ctx.adAccountScope().name());
    out.put("permissions", ctx.permissions());
    out.put("teamIds", ctx.teamIds());
    out.put("owner", ctx.owner());
    return out;
  }

  private AccessContext load(String orgId, String userId) {
    if (!rbac.tablesReady()) {
      return fallbackFromLegacy(orgId, userId);
    }
    rbac.ensureOrgRoles(orgId);
    String status =
        rbac.membershipStatus(orgId, userId)
            .orElseThrow(
                () ->
                    new ResponseStatusException(
                        HttpStatus.FORBIDDEN, "Not a member of this organization"));
    if (!"active".equalsIgnoreCase(status)) {
      var grant = rbac.activeSupportGrant(orgId, userId);
      if (grant.isEmpty()) {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Membership is not active");
      }
    }
    if (!users.isMember(orgId, userId)) {
      if (rbac.activeSupportGrant(orgId, userId).isPresent()) {
        return supportContext(orgId, userId);
      }
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not a member of this organization");
    }
    String roleId =
        rbac.memberRoleId(orgId, userId)
            .orElseGet(
                () -> {
                  String legacy = users.roleInOrg(orgId, userId).orElse("agent");
                  String code = RoleTemplates.fromLegacyRole(legacy);
                  String id = rbac.findRoleByCode(orgId, code).orElseThrow().id();
                  rbac.assignMemberRole(orgId, userId, id);
                  return id;
                });
    RbacStore.RoleRow role =
        rbac.findRole(orgId, roleId)
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Role is not available"));
    Set<String> perms = new LinkedHashSet<>(rbac.permissionsForRole(role.id()));
    if (RoleTemplates.ANALYST.equals(role.code()) && role.analystRecordAccess()) {
      perms.add("leads.view");
      perms.add("leads.view_assigned");
    }
    boolean owner = RoleTemplates.OWNER.equals(role.code()) || perms.contains("organization.transfer_ownership");
    return new AccessContext(
        orgId,
        userId,
        role.code(),
        role.name(),
        OrgRole.parse(RoleTemplates.toLegacyRole(role.code())),
        role.leadScope(),
        role.adScope(),
        Set.copyOf(perms),
        rbac.teamIds(orgId, userId),
        rbac.teammateIds(orgId, userId),
        rbac.assignedAdAccounts(orgId, userId),
        owner,
        false);
  }

  private AccessContext fallbackFromLegacy(String orgId, String userId) {
    if (!users.isMember(orgId, userId)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not a member of this organization");
    }
    String legacy = users.roleInOrg(orgId, userId).orElse("agent");
    String code = RoleTemplates.fromLegacyRole(legacy);
    Set<String> perms =
        new LinkedHashSet<>(
            PermissionCatalog.defaultRolePermissions().getOrDefault(code, Set.of()));
    if (RoleTemplates.OWNER.equals(code)) {
      perms.addAll(PermissionCatalog.ownerPermissions());
    }
    return new AccessContext(
        orgId,
        userId,
        code,
        RoleTemplates.displayName(code),
        OrgRole.parse(legacy),
        RoleTemplates.defaultLeadScope(code),
        RoleTemplates.defaultAdScope(code),
        Set.copyOf(perms),
        Set.of(),
        Set.of(userId),
        Set.of(),
        RoleTemplates.OWNER.equals(code),
        false);
  }

  private AccessContext supportContext(String orgId, String userId) {
    Set<String> read =
        Set.of(
            "organization.view",
            "users.view",
            "leads.view",
            "leads.view_all",
            "ads.view",
            "analytics.view",
            "reports.view");
    return new AccessContext(
        orgId,
        userId,
        "platform_support",
        "Platform Support",
        OrgRole.AGENT,
        DataScope.ALL_ORGANIZATION,
        DataScope.ALL_ORGANIZATION,
        read,
        Set.of(),
        Set.of(),
        Set.of(),
        false,
        true);
  }

  private AccessContext legacyOwner(String orgId, String userId) {
    return new AccessContext(
        orgId,
        userId,
        RoleTemplates.OWNER,
        RoleTemplates.displayName(RoleTemplates.OWNER),
        OrgRole.OWNER,
        DataScope.ALL_ORGANIZATION,
        DataScope.ALL_ORGANIZATION,
        PermissionCatalog.ownerPermissions(),
        Set.of(),
        Set.of(),
        Set.of(),
        true,
        false);
  }

  private void ensureUserActive(String userId) {
    try {
      Boolean deactivated = users.isDeactivated(userId);
      if (Boolean.TRUE.equals(deactivated)) {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is deactivated");
      }
    } catch (ResponseStatusException e) {
      throw e;
    } catch (Exception ignored) {
    }
  }

  private static Object field(AccessContext ctx, String perm, String value, boolean mask) {
    if (value == null) {
      return null;
    }
    if (ctx.has(perm) && !mask) {
      return value;
    }
    return maskValue(value);
  }

  private static String maskValue(String value) {
    if (value.length() <= 2) {
      return "••";
    }
    return value.charAt(0) + "••••" + value.charAt(value.length() - 1);
  }

  private static String maskName(String name) {
    if (name == null || name.isBlank()) {
      return name;
    }
    return name.charAt(0) + "•••";
  }

  private static String normalizeAct(String id) {
    return id.startsWith("act_") ? id : "act_" + id;
  }
}
