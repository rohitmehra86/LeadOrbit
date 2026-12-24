package com.leadorbit.security;

import java.util.Locale;
import java.util.Set;

public final class RoleTemplates {

  public static final String OWNER = "organization_owner";
  public static final String ADMIN = "organization_admin";
  public static final String MARKETING = "marketing_manager";
  public static final String CRM = "crm_manager";
  public static final String SALES_MANAGER = "sales_manager";
  public static final String SALES = "sales_executive";
  public static final String ANALYST = "analyst";
  public static final String CUSTOM = "custom";
  public static final String LEGACY_MANAGER = "legacy_manager";

  public static final Set<String> SYSTEM_CODES =
      Set.of(OWNER, ADMIN, MARKETING, CRM, SALES_MANAGER, SALES, ANALYST, LEGACY_MANAGER);

  private RoleTemplates() {}

  public static String fromLegacyRole(String role) {
    String raw = role == null ? "" : role.trim().toLowerCase(Locale.ROOT);
    return switch (raw) {
      case "owner", "organization_owner" -> OWNER;
      case "admin", "organization_admin" -> ADMIN;
      case "manager", "legacy_manager" -> LEGACY_MANAGER;
      case "marketing_manager" -> MARKETING;
      case "crm_manager", "crm" -> CRM;
      case "sales_manager", "team_leader" -> SALES_MANAGER;
      case "analyst", "viewer" -> ANALYST;
      case "sales_executive", "telecaller", "agent", "sales" -> SALES;
      default -> raw.isBlank() ? SALES : raw;
    };
  }

  public static String toLegacyRole(String templateCode) {
    String code = templateCode == null ? SALES : templateCode;
    return switch (code) {
      case OWNER -> "owner";
      case ADMIN -> "admin";
      case LEGACY_MANAGER, MARKETING, CRM, SALES_MANAGER -> "manager";
      default -> "agent";
    };
  }

  public static DataScope defaultLeadScope(String templateCode) {
    return switch (templateCode == null ? SALES : templateCode) {
      case OWNER, ADMIN, CRM, LEGACY_MANAGER -> DataScope.ALL_ORGANIZATION;
      case SALES_MANAGER -> DataScope.ASSIGNED_TEAM;
      case ANALYST -> DataScope.ALL_ORGANIZATION;
      default -> DataScope.ASSIGNED_ONLY;
    };
  }

  public static DataScope defaultAdScope(String templateCode) {
    return switch (templateCode == null ? SALES : templateCode) {
      case MARKETING -> DataScope.ASSIGNED_ONLY;
      case OWNER, ADMIN, LEGACY_MANAGER, ANALYST -> DataScope.ALL_ORGANIZATION;
      default -> DataScope.ASSIGNED_ONLY;
    };
  }

  public static String displayName(String code) {
    return switch (code == null ? "" : code) {
      case OWNER -> "Organization Owner";
      case ADMIN -> "Organization Admin";
      case MARKETING -> "Marketing / Campaign Manager";
      case CRM -> "CRM / Lead Manager";
      case SALES_MANAGER -> "Sales Manager / Team Leader";
      case SALES -> "Sales Executive / Telecaller";
      case ANALYST -> "Analyst / Viewer";
      case LEGACY_MANAGER -> "Manager (existing)";
      default -> "Custom Role";
    };
  }
}
