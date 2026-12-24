package com.leadorbit.security;

import java.util.Set;

public record AccessContext(
    String orgId,
    String userId,
    String roleCode,
    String roleName,
    OrgRole legacyRole,
    DataScope leadScope,
    DataScope adAccountScope,
    Set<String> permissions,
    Set<String> teamIds,
    Set<String> teammateIds,
    Set<String> assignedAdAccountIds,
    boolean owner,
    boolean supportAccess) {

  public boolean has(String permission) {
    return permissions.contains(permission);
  }
}
