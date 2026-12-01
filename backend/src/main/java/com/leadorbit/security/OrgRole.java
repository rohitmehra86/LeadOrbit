package com.leadorbit.security;

import java.util.Locale;
import java.util.Set;

public enum OrgRole {
  OWNER,
  ADMIN,
  MANAGER,
  AGENT;

  public static OrgRole parse(String raw) {
    if (raw == null || raw.isBlank()) {
      return AGENT;
    }
    return OrgRole.valueOf(raw.trim().toUpperCase(Locale.ROOT));
  }

  public boolean isAtLeast(OrgRole required) {
    return ordinal() <= required.ordinal(); // OWNER=0 ... AGENT=3
  }

  public static final Set<String> ASSIGNABLE =
      Set.of("admin", "manager", "agent");

  public boolean canManageBilling() {
    return this == OWNER || this == ADMIN;
  }

  public boolean canManageMeta() {
    return this == OWNER || this == ADMIN;
  }

  public boolean canManageTeam() {
    return this == OWNER || this == ADMIN;
  }

  public boolean canManageProperties() {
    return this == OWNER || this == ADMIN || this == MANAGER;
  }

  public boolean canAssignLeads() {
    return this == OWNER || this == ADMIN || this == MANAGER;
  }

  public boolean canLaunchCampaigns() {
    return this == OWNER || this == ADMIN || this == MANAGER;
  }
}
