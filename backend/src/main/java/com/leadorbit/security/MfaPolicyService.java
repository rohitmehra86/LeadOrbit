package com.leadorbit.security;

import com.leadorbit.store.RbacStore;
import com.leadorbit.store.UserStore;
import java.util.Locale;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MfaPolicyService {

  public static final String OPTIONAL = "optional";
  public static final String ADMINS = "admins";
  public static final String ALL = "all";
  private static final Set<String> POLICIES = Set.of(OPTIONAL, ADMINS, ALL);
  private static final Set<String> ADMIN_CODES =
      Set.of(RoleTemplates.OWNER, RoleTemplates.ADMIN, "owner", "admin");

  private final JdbcTemplate jdbc;
  private final UserStore users;
  private final RbacStore rbac;

  public MfaPolicyService(JdbcTemplate jdbc, UserStore users, RbacStore rbac) {
    this.jdbc = jdbc;
    this.users = users;
    this.rbac = rbac;
  }

  public String normalize(String policy) {
    String value = policy == null ? OPTIONAL : policy.trim().toLowerCase(Locale.ROOT);
    if (!POLICIES.contains(value)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "mfaPolicy must be optional, admins, or all");
    }
    return value;
  }

  public String policyForOrg(String orgId) {
    try {
      String value =
          jdbc.query(
                  "SELECT COALESCE(mfa_policy, 'optional') FROM lo_orgs WHERE id = ?",
                  (rs, i) -> rs.getString(1),
                  orgId)
              .stream()
              .findFirst()
              .orElse(OPTIONAL);
      return POLICIES.contains(value) ? value : OPTIONAL;
    } catch (Exception e) {
      return OPTIONAL;
    }
  }

  public void savePolicy(String orgId, String policy) {
    jdbc.update("UPDATE lo_orgs SET mfa_policy = ? WHERE id = ?", normalize(policy), orgId);
  }

  public boolean mfaEnabled(String userId) {
    return users.security(userId).mfaEnabled();
  }

  public boolean enrollmentRequired(String userId) {
    if (userId == null || userId.isBlank() || mfaEnabled(userId)) {
      return false;
    }
    return policyRequiresMfa(userId);
  }

  public boolean policyRequiresMfa(String userId) {
    if (userId == null || userId.isBlank()) {
      return false;
    }
    if (rbac.isPlatformSupport(userId)) {
      return true;
    }
    for (UserStore.Membership membership : users.listMemberships(userId)) {
      if (!users.isActiveMember(membership.orgId(), userId)) {
        continue;
      }
      String policy = policyForOrg(membership.orgId());
      if (ALL.equals(policy)) {
        return true;
      }
      if (ADMINS.equals(policy) && isOrgAdmin(membership.orgId(), userId, membership.role())) {
        return true;
      }
    }
    return false;
  }

  public void enforce(String userId) {
    if (enrollmentRequired(userId)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "MFA enrollment required");
    }
  }

  private boolean isOrgAdmin(String orgId, String userId, String legacyRole) {
    String legacy = legacyRole == null ? "" : legacyRole.trim().toLowerCase(Locale.ROOT);
    if ("owner".equals(legacy) || "admin".equals(legacy)) {
      return true;
    }
    try {
      return rbac.memberRoleId(orgId, userId)
          .flatMap(roleId -> rbac.findRole(orgId, roleId))
          .map(role -> ADMIN_CODES.contains(role.code()))
          .orElse(false);
    } catch (Exception e) {
      return false;
    }
  }
}
