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

  /** Connect / reconnect org Meta Ad Account (customer-owned). Any member may do this. */
  public boolean canManageMeta() {
    return true;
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

  /** Create PAUSED Meta campaigns via Wizard / Launch. Any signed-in org member. */
  public boolean canLaunchCampaigns() {
    return true;
  }

  /** Turn campaigns ACTIVE (spend). Keep to owners/admins/managers. */
  public boolean canActivateCampaigns() {
    return this == OWNER || this == ADMIN || this == MANAGER;
  }
}
