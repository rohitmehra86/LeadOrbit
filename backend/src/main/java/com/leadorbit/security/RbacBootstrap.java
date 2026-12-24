package com.leadorbit.security;

import com.leadorbit.store.RbacStore;
import com.leadorbit.store.UserStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class RbacBootstrap {

  private final RbacStore rbac;
  private final UserStore users;
  private final JdbcTemplate jdbc;

  public RbacBootstrap(RbacStore rbac, UserStore users, JdbcTemplate jdbc) {
    this.rbac = rbac;
    this.users = users;
    this.jdbc = jdbc;
  }

  public void ensureOrg(String orgId) {
    if (!rbac.tablesReady()) {
      return;
    }
    rbac.ensureOrgRoles(orgId);
    jdbc.query(
        "SELECT user_id, role FROM lo_org_members WHERE org_id = ?",
        (rs, i) -> {
          String userId = rs.getString("user_id");
          if (rbac.memberRoleId(orgId, userId).isEmpty()) {
            String code = RoleTemplates.fromLegacyRole(rs.getString("role"));
            rbac.findRoleByCode(orgId, code)
                .ifPresent(role -> rbac.assignMemberRole(orgId, userId, role.id()));
          }
          return userId;
        },
        orgId);
  }

  public void onMemberAdded(String orgId, String userId, String role) {
    if (!rbac.tablesReady()) {
      return;
    }
    ensureOrg(orgId);
    String code = RoleTemplates.fromLegacyRole(role);
    rbac.findRoleByCode(orgId, code).ifPresent(r -> rbac.assignMemberRole(orgId, userId, r.id()));
  }

  public void onOrgCreated(String orgId, String ownerId) {
    onMemberAdded(orgId, ownerId, "owner");
  }
}
