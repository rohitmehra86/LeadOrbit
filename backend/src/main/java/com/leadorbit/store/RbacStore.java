package com.leadorbit.store;

import com.leadorbit.security.DataScope;
import com.leadorbit.security.PermissionCatalog;
import com.leadorbit.security.RoleTemplates;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RbacStore {

  public record RoleRow(
      String id,
      String orgId,
      String code,
      String name,
      String description,
      boolean systemRole,
      DataScope leadScope,
      DataScope adScope,
      boolean analystRecordAccess) {}

  public record MemberRow(
      String orgId,
      String userId,
      String email,
      String fullName,
      String legacyRole,
      String status,
      String roleId,
      String roleCode,
      String roleName,
      DataScope leadScope,
      Instant lastLoginAt,
      Instant createdAt) {}

  private final JdbcTemplate jdbc;

  public RbacStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public boolean tablesReady() {
    try {
      jdbc.queryForObject("SELECT COUNT(*) FROM lo_permissions", Integer.class);
      return true;
    } catch (Exception e) {
      return false;
    }
  }

  public void seedPermissionCatalog() {
    for (PermissionCatalog.PermissionDef def : PermissionCatalog.all()) {
      Integer n =
          jdbc.queryForObject(
              "SELECT COUNT(*) FROM lo_permissions WHERE code = ?", Integer.class, def.code());
      if (n != null && n > 0) {
        continue;
      }
      jdbc.update(
          """
          INSERT INTO lo_permissions (code, module, label, sensitive, description)
          VALUES (?, ?, ?, ?, ?)
          """,
          def.code(),
          def.module(),
          def.label(),
          def.sensitive(),
          def.description());
    }
  }

  public void ensureOrgRoles(String orgId) {
    seedPermissionCatalog();
    for (String code : RoleTemplates.SYSTEM_CODES) {
      Optional<RoleRow> existing = findRoleByCode(orgId, code);
      if (existing.isPresent()) {
        continue;
      }
      String id = UUID.randomUUID().toString();
      jdbc.update(
          """
          INSERT INTO lo_roles
            (id, org_id, code, name, description, system_role, lead_scope, ad_account_scope, analyst_record_access)
          VALUES (?, ?, ?, ?, ?, TRUE, ?, ?, FALSE)
          """,
          id,
          orgId,
          code,
          RoleTemplates.displayName(code),
          RoleTemplates.displayName(code),
          RoleTemplates.defaultLeadScope(code).name(),
          RoleTemplates.defaultAdScope(code).name());
      Set<String> perms = PermissionCatalog.defaultRolePermissions().getOrDefault(code, Set.of());
      for (String perm : perms) {
        jdbc.update(
            "INSERT INTO lo_role_permissions (role_id, permission_code) VALUES (?, ?)", id, perm);
      }
    }
  }

  public Optional<RoleRow> findRoleByCode(String orgId, String code) {
    return jdbc
        .query(
            """
            SELECT id, org_id, code, name, description, system_role, lead_scope, ad_account_scope, analyst_record_access
            FROM lo_roles WHERE org_id = ? AND code = ? AND deleted_at IS NULL
            """,
            (rs, i) -> mapRole(rs),
            orgId,
            code)
        .stream()
        .findFirst();
  }

  public Optional<RoleRow> findRole(String orgId, String roleId) {
    return jdbc
        .query(
            """
            SELECT id, org_id, code, name, description, system_role, lead_scope, ad_account_scope, analyst_record_access
            FROM lo_roles WHERE org_id = ? AND id = ? AND deleted_at IS NULL
            """,
            (rs, i) -> mapRole(rs),
            orgId,
            roleId)
        .stream()
        .findFirst();
  }

  public List<RoleRow> listRoles(String orgId) {
    return jdbc.query(
        """
        SELECT id, org_id, code, name, description, system_role, lead_scope, ad_account_scope, analyst_record_access
        FROM lo_roles WHERE org_id = ? AND deleted_at IS NULL
        ORDER BY system_role DESC, name
        """,
        (rs, i) -> mapRole(rs),
        orgId);
  }

  public Set<String> permissionsForRole(String roleId) {
    return new LinkedHashSet<>(
        jdbc.query(
            "SELECT permission_code FROM lo_role_permissions WHERE role_id = ?",
            (rs, i) -> rs.getString(1),
            roleId));
  }

  public void replaceRolePermissions(String roleId, Set<String> permissions) {
    jdbc.update("DELETE FROM lo_role_permissions WHERE role_id = ?", roleId);
    for (String code : permissions) {
      jdbc.update(
          "INSERT INTO lo_role_permissions (role_id, permission_code) VALUES (?, ?)", roleId, code);
    }
  }

  public String createCustomRole(
      String orgId, String name, String description, DataScope leadScope, DataScope adScope) {
    String id = UUID.randomUUID().toString();
    String code = "custom_" + id.substring(0, 8);
    jdbc.update(
        """
        INSERT INTO lo_roles
          (id, org_id, code, name, description, system_role, lead_scope, ad_account_scope, analyst_record_access)
        VALUES (?, ?, ?, ?, ?, FALSE, ?, ?, FALSE)
        """,
        id,
        orgId,
        code,
        name,
        description,
        leadScope.name(),
        adScope.name());
    return id;
  }

  public void updateRole(
      String orgId,
      String roleId,
      String name,
      DataScope leadScope,
      DataScope adScope,
      boolean analystRecordAccess) {
    jdbc.update(
        """
        UPDATE lo_roles
        SET name = ?, lead_scope = ?, ad_account_scope = ?, analyst_record_access = ?, updated_at = CURRENT_TIMESTAMP
        WHERE org_id = ? AND id = ? AND deleted_at IS NULL
        """,
        name,
        leadScope.name(),
        adScope.name(),
        analystRecordAccess,
        orgId,
        roleId);
  }

  public int countMembersWithRole(String orgId, String roleId) {
    Integer n =
        jdbc.queryForObject(
            """
            SELECT COUNT(*) FROM lo_member_roles mr
            JOIN lo_org_members m ON m.org_id = mr.org_id AND m.user_id = mr.user_id
            WHERE mr.org_id = ? AND mr.role_id = ?
            """,
            Integer.class,
            orgId,
            roleId);
    return n == null ? 0 : n;
  }

  public void softDeleteRole(String orgId, String roleId) {
    jdbc.update(
        "UPDATE lo_roles SET deleted_at = CURRENT_TIMESTAMP WHERE org_id = ? AND id = ? AND system_role = FALSE",
        orgId,
        roleId);
  }

  public void assignMemberRole(String orgId, String userId, String roleId) {
    jdbc.update("DELETE FROM lo_member_roles WHERE org_id = ? AND user_id = ?", orgId, userId);
    jdbc.update(
        "INSERT INTO lo_member_roles (org_id, user_id, role_id) VALUES (?, ?, ?)",
        orgId,
        userId,
        roleId);
    RoleRow role = findRole(orgId, roleId).orElseThrow();
    jdbc.update(
        "UPDATE lo_org_members SET role = ? WHERE org_id = ? AND user_id = ?",
        RoleTemplates.toLegacyRole(role.code()),
        orgId,
        userId);
  }

  public Optional<String> memberRoleId(String orgId, String userId) {
    return jdbc
        .query(
            "SELECT role_id FROM lo_member_roles WHERE org_id = ? AND user_id = ?",
            (rs, i) -> rs.getString(1),
            orgId,
            userId)
        .stream()
        .findFirst();
  }

  public Optional<String> membershipStatus(String orgId, String userId) {
    try {
      return jdbc
          .query(
              "SELECT COALESCE(status, 'active') FROM lo_org_members WHERE org_id = ? AND user_id = ?",
              (rs, i) -> rs.getString(1),
              orgId,
              userId)
          .stream()
          .findFirst();
    } catch (Exception e) {
      return jdbc
          .query(
              "SELECT role FROM lo_org_members WHERE org_id = ? AND user_id = ?",
              (rs, i) -> "active",
              orgId,
              userId)
          .stream()
          .findFirst();
    }
  }

  public void setMembershipStatus(String orgId, String userId, String status) {
    jdbc.update(
        "UPDATE lo_org_members SET status = ? WHERE org_id = ? AND user_id = ?",
        status,
        orgId,
        userId);
  }

  public void removeMember(String orgId, String userId) {
    clearTeamManagerForUser(orgId, userId);
    jdbc.update("DELETE FROM lo_member_roles WHERE org_id = ? AND user_id = ?", orgId, userId);
    jdbc.update("DELETE FROM lo_team_members WHERE org_id = ? AND user_id = ?", orgId, userId);
    jdbc.update("DELETE FROM lo_org_members WHERE org_id = ? AND user_id = ?", orgId, userId);
  }

  public void clearTeamManagerForUser(String orgId, String userId) {
    jdbc.update(
        """
        UPDATE lo_teams SET manager_user_id = NULL, updated_at = CURRENT_TIMESTAMP
        WHERE org_id = ? AND manager_user_id = ?
        """,
        orgId,
        userId);
  }

  public int ownerCount(String orgId) {
    Integer n =
        jdbc.queryForObject(
            """
            SELECT COUNT(*) FROM lo_member_roles mr
            JOIN lo_roles r ON r.id = mr.role_id
            JOIN lo_org_members m ON m.org_id = mr.org_id AND m.user_id = mr.user_id
            WHERE mr.org_id = ? AND r.code = ? AND COALESCE(m.status, 'active') = 'active'
            """,
            Integer.class,
            orgId,
            RoleTemplates.OWNER);
    if (n != null && n > 0) {
      return n;
    }
    Integer legacy =
        jdbc.queryForObject(
            """
            SELECT COUNT(*) FROM lo_org_members
            WHERE org_id = ? AND lower(role) = 'owner' AND COALESCE(status, 'active') = 'active'
            """,
            Integer.class,
            orgId);
    return legacy == null ? 0 : legacy;
  }

  public List<MemberRow> listMembers(String orgId) {
    return jdbc.query(
        """
        SELECT m.org_id, m.user_id, u.email, u.full_name, m.role AS legacy_role,
               COALESCE(m.status, 'active') AS status,
               r.id AS role_id, r.code AS role_code, r.name AS role_name, r.lead_scope,
               u.last_login_at, m.created_at
        FROM lo_org_members m
        JOIN lo_users u ON u.id = m.user_id
        LEFT JOIN lo_member_roles mr ON mr.org_id = m.org_id AND mr.user_id = m.user_id
        LEFT JOIN lo_roles r ON r.id = mr.role_id
        WHERE m.org_id = ?
        ORDER BY u.full_name
        """,
        (rs, i) ->
            new MemberRow(
                rs.getString("org_id"),
                rs.getString("user_id"),
                rs.getString("email"),
                rs.getString("full_name"),
                rs.getString("legacy_role"),
                rs.getString("status"),
                rs.getString("role_id"),
                rs.getString("role_code"),
                rs.getString("role_name"),
                rs.getString("lead_scope") == null
                    ? DataScope.ASSIGNED_ONLY
                    : DataScope.parse(rs.getString("lead_scope")),
                toInstant(rs.getTimestamp("last_login_at")),
                toInstant(rs.getTimestamp("created_at"))),
        orgId);
  }

  public Set<String> teamIds(String orgId, String userId) {
    return new LinkedHashSet<>(
        jdbc.query(
            "SELECT team_id FROM lo_team_members WHERE org_id = ? AND user_id = ?",
            (rs, i) -> rs.getString(1),
            orgId,
            userId));
  }

  public Set<String> teammateIds(String orgId, String userId) {
    Set<String> teams = teamIds(orgId, userId);
    if (teams.isEmpty()) {
      return Set.of(userId);
    }
    String placeholders = String.join(",", teams.stream().map(t -> "?").toList());
    List<Object> args = new ArrayList<>();
    args.add(orgId);
    args.addAll(teams);
    return new LinkedHashSet<>(
        jdbc.query(
            "SELECT DISTINCT user_id FROM lo_team_members WHERE org_id = ? AND team_id IN ("
                + placeholders
                + ")",
            (rs, i) -> rs.getString(1),
            args.toArray()));
  }

  public Set<String> assignedAdAccounts(String orgId, String userId) {
    return new LinkedHashSet<>(
        jdbc.query(
            "SELECT ad_account_id FROM lo_member_ad_accounts WHERE org_id = ? AND user_id = ?",
            (rs, i) -> rs.getString(1),
            orgId,
            userId));
  }

  public void assignAdAccount(String orgId, String userId, String adAccountId) {
    Integer n =
        jdbc.queryForObject(
            """
            SELECT COUNT(*) FROM lo_member_ad_accounts
            WHERE org_id = ? AND user_id = ? AND ad_account_id = ?
            """,
            Integer.class,
            orgId,
            userId,
            adAccountId);
    if (n != null && n > 0) {
      return;
    }
    jdbc.update(
        "INSERT INTO lo_member_ad_accounts (org_id, user_id, ad_account_id) VALUES (?, ?, ?)",
        orgId,
        userId,
        adAccountId);
  }

  public List<Map<String, Object>> listTeams(String orgId) {
    return jdbc.query(
        """
        SELECT id, name, manager_user_id, created_at FROM lo_teams
        WHERE org_id = ? AND deleted_at IS NULL ORDER BY name
        """,
        (rs, i) -> {
          Map<String, Object> row = new LinkedHashMap<>();
          row.put("id", rs.getString("id"));
          row.put("name", rs.getString("name"));
          row.put("managerUserId", rs.getString("manager_user_id"));
          row.put(
              "memberIds",
              jdbc.query(
                  "SELECT user_id FROM lo_team_members WHERE org_id = ? AND team_id = ?",
                  (r, n) -> r.getString(1),
                  orgId,
                  rs.getString("id")));
          return row;
        },
        orgId);
  }

  public String createTeam(String orgId, String name) {
    String id = UUID.randomUUID().toString();
    jdbc.update("INSERT INTO lo_teams (id, org_id, name) VALUES (?, ?, ?)", id, orgId, name);
    return id;
  }

  public void setTeamManager(String orgId, String teamId, String managerUserId) {
    jdbc.update("""
      UPDATE lo_teams SET manager_user_id = ?, updated_at = CURRENT_TIMESTAMP
      WHERE org_id = ? AND id = ? AND deleted_at IS NULL
      """, managerUserId, orgId, teamId);
  }

  public void renameTeam(String orgId, String teamId, String name) {
    jdbc.update(
        "UPDATE lo_teams SET name = ?, updated_at = CURRENT_TIMESTAMP WHERE org_id = ? AND id = ?",
        name,
        orgId,
        teamId);
  }

  public boolean deleteTeam(String orgId, String teamId) {
    jdbc.update("DELETE FROM lo_team_members WHERE team_id = ? AND org_id = ?", teamId, orgId);
    return jdbc.update(
            """
            UPDATE lo_teams SET manager_user_id = NULL, deleted_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
            WHERE org_id = ? AND id = ? AND deleted_at IS NULL
            """,
            orgId,
            teamId)
        > 0;
  }

  public void setTeamMembers(String orgId, String teamId, List<String> userIds) {
    jdbc.update("DELETE FROM lo_team_members WHERE team_id = ? AND org_id = ?", teamId, orgId);
    for (String userId : userIds) {
      jdbc.update(
          "INSERT INTO lo_team_members (team_id, org_id, user_id) VALUES (?, ?, ?)",
          teamId,
          orgId,
          userId);
    }
  }

  public void audit(
      String orgId,
      String actorId,
      String action,
      String resourceType,
      String resourceId,
      String detail) {
    try {
      jdbc.update(
          """
          INSERT INTO lo_audit_log
            (id, org_id, user_id, action, detail, resource_type, resource_id)
          VALUES (?, ?, ?, ?, ?, ?, ?)
          """,
          UUID.randomUUID().toString(),
          orgId,
          actorId,
          action,
          detail,
          resourceType,
          resourceId);
    } catch (Exception e) {
      jdbc.update(
          "INSERT INTO lo_audit_log (id, org_id, user_id, action, detail) VALUES (?, ?, ?, ?, ?)",
          UUID.randomUUID().toString(),
          orgId,
          actorId,
          action,
          detail);
    }
  }

  public List<Map<String, Object>> listAudit(String orgId, int limit) {
    return jdbc.query(
        """
        SELECT id, user_id, action, detail, created_at
        FROM lo_audit_log WHERE org_id = ? ORDER BY created_at DESC LIMIT ?
        """,
        (rs, i) -> {
          Map<String, Object> row = new LinkedHashMap<>();
          row.put("id", rs.getString("id"));
          row.put("userId", rs.getString("user_id"));
          row.put("action", rs.getString("action"));
          row.put("detail", rs.getString("detail"));
          row.put("createdAt", String.valueOf(rs.getTimestamp("created_at")));
          return row;
        },
        orgId,
        limit);
  }

  public String createApproval(
      String orgId,
      String requesterId,
      String action,
      String resourceType,
      String resourceId,
      String payload,
      Instant expiresAt) {
    String id = UUID.randomUUID().toString();
    jdbc.update(
        """
        INSERT INTO lo_approval_requests
          (id, org_id, requester_id, action, resource_type, resource_id, payload, status, expires_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, 'pending', ?)
        """,
        id,
        orgId,
        requesterId,
        action,
        resourceType,
        resourceId,
        payload,
        Timestamp.from(expiresAt));
    return id;
  }

  public List<Map<String, Object>> listApprovals(String orgId) {
    return jdbc.query(
        """
        SELECT id, requester_id, action, resource_type, resource_id, status, expires_at, created_at
        FROM lo_approval_requests WHERE org_id = ? ORDER BY created_at DESC
        """,
        (rs, i) -> {
          Map<String, Object> row = new LinkedHashMap<>();
          row.put("id", rs.getString("id"));
          row.put("requesterId", rs.getString("requester_id"));
          row.put("action", rs.getString("action"));
          row.put("resourceType", rs.getString("resource_type"));
          row.put("resourceId", rs.getString("resource_id"));
          row.put("status", rs.getString("status"));
          row.put("expiresAt", String.valueOf(rs.getTimestamp("expires_at")));
          row.put("createdAt", String.valueOf(rs.getTimestamp("created_at")));
          return row;
        },
        orgId);
  }

  public Optional<Map<String, Object>> findApproval(String orgId, String id) {
    return listApprovals(orgId).stream().filter(r -> id.equals(r.get("id"))).findFirst();
  }

  public void decideApproval(String orgId, String id, String actorId, String decision, String note) {
    jdbc.update(
        """
        UPDATE lo_approval_requests
        SET status = ?, decided_at = CURRENT_TIMESTAMP, decided_by = ?
        WHERE org_id = ? AND id = ? AND status = 'pending'
        """,
        decision,
        actorId,
        orgId,
        id);
    jdbc.update(
        """
        INSERT INTO lo_approval_actions (id, request_id, actor_id, decision, note)
        VALUES (?, ?, ?, ?, ?)
        """,
        UUID.randomUUID().toString(),
        id,
        actorId,
        decision,
        note);
  }

  public boolean consumeApproved(String orgId, String requesterId, String action, String resourceId) {
    try {
      List<String> ids =
          jdbc.query(
              """
              SELECT id FROM lo_approval_requests
              WHERE org_id = ? AND requester_id = ? AND action = ? AND status = 'approved'
                AND (expires_at IS NULL OR expires_at > CURRENT_TIMESTAMP)
                AND (? IS NULL OR resource_id = ? OR resource_id IS NULL)
              ORDER BY decided_at DESC
              """,
              (rs, i) -> rs.getString(1),
              orgId,
              requesterId,
              action,
              resourceId,
              resourceId);
      if (ids.isEmpty()) {
        return false;
      }
      jdbc.update(
          "UPDATE lo_approval_requests SET status = 'consumed' WHERE id = ? AND status = 'approved'",
          ids.get(0));
      return true;
    } catch (Exception e) {
      return false;
    }
  }

  public List<Map<String, Object>> listApprovalPolicies(String orgId) {
    try {
      return jdbc.query(
          "SELECT action, enabled, threshold_value FROM lo_approval_policies WHERE org_id = ? ORDER BY action",
          (rs, i) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("action", rs.getString("action"));
            row.put("enabled", rs.getBoolean("enabled"));
            row.put("threshold", rs.getObject("threshold_value"));
            return row;
          },
          orgId);
    } catch (Exception e) {
      return List.of();
    }
  }

  public boolean approvalRequired(String orgId, String action) {
    try {
      Integer n =
          jdbc.queryForObject(
              """
              SELECT COUNT(*) FROM lo_approval_policies
              WHERE org_id = ? AND action = ? AND enabled = TRUE
              """,
              Integer.class,
              orgId,
              action);
      return n != null && n > 0;
    } catch (Exception e) {
      return false;
    }
  }

  public void upsertApprovalPolicy(String orgId, String action, boolean enabled, Integer threshold) {
    Integer n =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM lo_approval_policies WHERE org_id = ? AND action = ?",
            Integer.class,
            orgId,
            action);
    if (n != null && n > 0) {
      jdbc.update(
          "UPDATE lo_approval_policies SET enabled = ?, threshold_value = ? WHERE org_id = ? AND action = ?",
          enabled,
          threshold,
          orgId,
          action);
      return;
    }
    jdbc.update(
        """
        INSERT INTO lo_approval_policies (org_id, action, enabled, threshold_value)
        VALUES (?, ?, ?, ?)
        """,
        orgId,
        action,
        enabled,
        threshold);
  }

  public Optional<String> activeSupportGrant(String orgId, String userId) {
    try {
      return jdbc
          .query(
              """
              SELECT id FROM lo_support_access_grants
              WHERE org_id = ? AND support_user_id = ? AND revoked_at IS NULL
                AND expires_at > CURRENT_TIMESTAMP
              """,
              (rs, i) -> rs.getString(1),
              orgId,
              userId)
          .stream()
          .findFirst();
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  public boolean isPlatformSupport(String userId) {
    try {
      Integer n =
          jdbc.queryForObject(
              "SELECT COUNT(*) FROM lo_platform_support WHERE user_id = ? AND active = TRUE",
              Integer.class,
              userId);
      return n != null && n > 0;
    } catch (Exception e) {
      return false;
    }
  }

  public String grantSupportAccess(
      String orgId, String supportUserId, String grantedBy, Instant expiresAt, String reason) {
    String id = UUID.randomUUID().toString();
    jdbc.update(
        """
        INSERT INTO lo_support_access_grants
          (id, org_id, support_user_id, granted_by, reason, expires_at)
        VALUES (?, ?, ?, ?, ?, ?)
        """,
        id,
        orgId,
        supportUserId,
        grantedBy,
        reason,
        Timestamp.from(expiresAt));
    return id;
  }

  private static RoleRow mapRole(java.sql.ResultSet rs) throws java.sql.SQLException {
    return new RoleRow(
        rs.getString("id"),
        rs.getString("org_id"),
        rs.getString("code"),
        rs.getString("name"),
        rs.getString("description"),
        rs.getBoolean("system_role"),
        DataScope.parse(rs.getString("lead_scope")),
        DataScope.parse(rs.getString("ad_account_scope")),
        rs.getBoolean("analyst_record_access"));
  }

  private static Instant toInstant(Timestamp ts) {
    return ts == null ? null : ts.toInstant();
  }
}
