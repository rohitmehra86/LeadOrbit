package com.leadorbit.security;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Central permission registry. Authorization decisions must use these codes, never role names.
 */
public final class PermissionCatalog {

  public record PermissionDef(
      String code, String module, String label, boolean sensitive, String description) {}

  private static final List<PermissionDef> ALL = new ArrayList<>();
  private static final Map<String, PermissionDef> BY_CODE = new LinkedHashMap<>();

  static {
    add("organization.view", "organization", "View organization", false);
    add("organization.settings.manage", "organization", "Manage organization settings", false);
    add("organization.security.manage", "organization", "Manage security settings", true);
    add("organization.transfer_ownership", "organization", "Transfer ownership", true);
    add("organization.delete", "organization", "Delete organization", true);
    add("users.view", "users", "View users", false);
    add("users.invite", "users", "Invite users", false);
    add("users.edit", "users", "Edit users", false);
    add("users.deactivate", "users", "Deactivate users", true);
    add("users.reactivate", "users", "Reactivate users", false);
    add("users.remove", "users", "Remove membership", true);
    add("users.assign_roles", "users", "Assign roles", true);
    add("teams.view", "teams", "View teams", false);
    add("teams.create", "teams", "Create teams", false);
    add("teams.edit", "teams", "Edit teams", false);
    add("teams.delete", "teams", "Delete teams", true);
    add("teams.assign_members", "teams", "Assign team members", false);
    add("roles.view", "roles", "View roles", false);
    add("roles.create", "roles", "Create roles", true);
    add("roles.edit", "roles", "Edit roles", true);
    add("roles.delete", "roles", "Delete roles", true);
    add("permissions.view", "roles", "View permissions", false);
    add("permissions.manage", "roles", "Manage permissions", true);

    add("ads.view", "ads", "View ads", false);
    add("ads.create", "ads", "Create ads", false);
    add("ads.edit", "ads", "Edit ads", false);
    add("ads.delete", "ads", "Delete ads", true);
    add("ads.publish", "ads", "Publish ads", true);
    add("ads.pause", "ads", "Pause ads", false);
    add("ads.duplicate", "ads", "Duplicate ads", false);
    add("ads.manage_budget", "ads", "Manage advertising budgets", true);
    add("ads.manage_creatives", "ads", "Manage creatives", false);
    add("ads.view_analytics", "ads", "View campaign analytics", false);
    add("ads.export_reports", "ads", "Export campaign reports", true);
    add("ad_accounts.view", "ads", "View advertising accounts", false);
    add("ad_accounts.assign", "ads", "Assign advertising accounts", true);
    add("ad_accounts.manage", "ads", "Manage advertising accounts", true);
    add("ad_accounts.connect", "ads", "Connect advertising accounts", true);
    add("ad_accounts.disconnect", "ads", "Disconnect advertising accounts", true);
    add("integrations.view", "integrations", "View integrations", false);
    add("integrations.manage", "integrations", "Manage integrations", true);
    add("integrations.reauthorize", "integrations", "Reauthorize integrations", true);

    add("leads.view", "leads", "View leads", false);
    add("leads.view_all", "leads", "View all organization leads", false);
    add("leads.view_assigned", "leads", "View assigned leads", false);
    add("leads.view_team", "leads", "View team leads", false);
    add("leads.view_created", "leads", "View leads created by me", false);
    add("leads.create", "leads", "Create leads", false);
    add("leads.edit", "leads", "Edit leads", false);
    add("leads.delete", "leads", "Delete leads", true);
    add("leads.archive", "leads", "Archive leads", true);
    add("leads.restore", "leads", "Restore leads", false);
    add("leads.assign", "leads", "Assign leads", false);
    add("leads.reassign", "leads", "Reassign leads", false);
    add("leads.bulk_assign", "leads", "Bulk assign leads", true);
    add("leads.import", "leads", "Import leads", true);
    add("leads.export", "leads", "Export leads", true);
    add("leads.merge", "leads", "Merge leads", true);
    add("leads.deduplicate", "leads", "Deduplicate leads", true);
    add("leads.bulk_update", "leads", "Bulk update leads", true);
    add("leads.manage_sources", "leads", "Manage lead sources", false);
    add("leads.manage_pipeline", "leads", "Manage lead pipelines", false);
    add("leads.manage_statuses", "leads", "Manage lead statuses", false);
    add("leads.view_activity", "leads", "View lead activity", false);
    add("leads.view_phone", "privacy", "View lead phone numbers", false);
    add("leads.view_email", "privacy", "View lead email addresses", false);
    add("leads.view_personal_details", "privacy", "View personal lead details", false);
    add("leads.view_budget", "privacy", "View lead budget", false);
    add("leads.view_customer_conversations", "privacy", "View customer conversations", false);
    add("leads.edit_sensitive_fields", "privacy", "Edit sensitive lead fields", true);
    add("leads.mask_sensitive_fields", "privacy", "Mask sensitive lead fields", false);

    add("followups.view", "sales", "View follow-ups", false);
    add("followups.create", "sales", "Create follow-ups", false);
    add("followups.edit", "sales", "Edit follow-ups", false);
    add("followups.delete", "sales", "Delete follow-ups", false);
    add("calls.log", "sales", "Log calls", false);
    add("calls.view", "sales", "View calls", false);
    add("calls.recording.view", "sales", "View call recordings", true);
    add("leads.add_notes", "sales", "Add lead notes", false);
    add("leads.update_status", "sales", "Update lead status", false);
    add("leads.update_conversion", "sales", "Update conversion details", false);
    add("site_visits.view", "sales", "View site visits", false);
    add("site_visits.create", "sales", "Schedule site visits", false);
    add("site_visits.edit", "sales", "Edit site visits", false);
    add("site_visits.cancel", "sales", "Cancel site visits", false);
    add("sales_targets.view", "sales", "View sales targets", false);
    add("sales_targets.manage", "sales", "Manage sales targets", false);
    add("sales_performance.view_personal", "sales", "View personal performance", false);
    add("sales_performance.view_team", "sales", "View team performance", false);
    add("sales_performance.view_all", "sales", "View organization performance", false);

    add("whatsapp.view", "whatsapp", "View WhatsApp", false);
    add("whatsapp.connect", "whatsapp", "Connect WhatsApp", true);
    add("whatsapp.manage_templates", "whatsapp", "Manage WhatsApp templates", false);
    add("whatsapp.send_messages", "whatsapp", "Send WhatsApp messages", false);
    add("whatsapp.manage_campaigns", "whatsapp", "Manage WhatsApp campaigns", true);
    add("whatsapp.view_conversations", "whatsapp", "View WhatsApp conversations", false);
    add("whatsapp.export_conversations", "whatsapp", "Export WhatsApp conversations", true);

    add("analytics.view", "analytics", "View analytics", false);
    add("analytics.campaign.view", "analytics", "View campaign analytics", false);
    add("analytics.team.view", "analytics", "View team analytics", false);
    add("analytics.personal.view", "analytics", "View personal dashboard", false);
    add("analytics.organization.view", "analytics", "View organization analytics", false);
    add("analytics.export", "analytics", "Export analytics", true);
    add("reports.view", "analytics", "View reports", false);
    add("reports.create", "analytics", "Create reports", false);
    add("reports.export", "analytics", "Export reports", true);

    add("billing.view", "billing", "View billing", false);
    add("billing.manage", "billing", "Manage billing", true);
    add("billing.change_plan", "billing", "Change plan", true);
    add("billing.manage_payment_methods", "billing", "Manage payment methods", true);
    add("billing.view_invoices", "billing", "View invoices", false);
    add("billing.manage_invoices", "billing", "Manage invoices", true);
  }

  private PermissionCatalog() {}

  private static void add(String code, String module, String label, boolean sensitive) {
    PermissionDef def = new PermissionDef(code, module, label, sensitive, label);
    ALL.add(def);
    BY_CODE.put(code, def);
  }

  public static List<PermissionDef> all() {
    return List.copyOf(ALL);
  }

  public static boolean known(String code) {
    return BY_CODE.containsKey(code);
  }

  public static PermissionDef require(String code) {
    PermissionDef def = BY_CODE.get(code);
    if (def == null) {
      throw new IllegalArgumentException("Unknown permission: " + code);
    }
    return def;
  }

  public static Set<String> codes() {
    return Set.copyOf(BY_CODE.keySet());
  }

  public static Set<String> ownerPermissions() {
    return codes();
  }

  public static Map<String, Set<String>> defaultRolePermissions() {
    Map<String, Set<String>> map = new LinkedHashMap<>();
    map.put(RoleTemplates.OWNER, ownerPermissions());
    map.put(RoleTemplates.ADMIN, adminPermissions());
    map.put(RoleTemplates.MARKETING, marketingPermissions());
    map.put(RoleTemplates.CRM, crmPermissions());
    map.put(RoleTemplates.SALES_MANAGER, salesManagerPermissions());
    map.put(RoleTemplates.SALES, salesPermissions());
    map.put(RoleTemplates.ANALYST, analystPermissions());
    map.put(RoleTemplates.LEGACY_MANAGER, legacyManagerPermissions());
    return map;
  }

  private static Set<String> set(String... codes) {
    return new LinkedHashSet<>(List.of(codes));
  }

  private static Set<String> adminPermissions() {
    Set<String> p = new LinkedHashSet<>(ownerPermissions());
    p.remove("organization.transfer_ownership");
    p.remove("organization.delete");
    p.remove("billing.manage");
    p.remove("billing.change_plan");
    p.remove("billing.manage_payment_methods");
    p.remove("billing.manage_invoices");
    p.add("billing.view");
    p.add("billing.view_invoices");
    return p;
  }

  private static Set<String> marketingPermissions() {
    return set(
        "organization.view",
        "ads.view",
        "ads.create",
        "ads.edit",
        "ads.delete",
        "ads.publish",
        "ads.pause",
        "ads.duplicate",
        "ads.manage_creatives",
        "ads.view_analytics",
        "ads.export_reports",
        "ad_accounts.view",
        "integrations.view",
        "analytics.view",
        "analytics.campaign.view",
        "analytics.personal.view",
        "reports.view",
        "sales_performance.view_personal");
  }

  private static Set<String> crmPermissions() {
    return set(
        "organization.view",
        "users.view",
        "teams.view",
        "leads.view",
        "leads.view_all",
        "leads.view_assigned",
        "leads.view_team",
        "leads.view_created",
        "leads.create",
        "leads.edit",
        "leads.archive",
        "leads.restore",
        "leads.assign",
        "leads.reassign",
        "leads.bulk_assign",
        "leads.import",
        "leads.export",
        "leads.merge",
        "leads.deduplicate",
        "leads.bulk_update",
        "leads.manage_sources",
        "leads.manage_pipeline",
        "leads.manage_statuses",
        "leads.view_activity",
        "leads.view_phone",
        "leads.view_email",
        "leads.view_personal_details",
        "leads.view_budget",
        "leads.view_customer_conversations",
        "leads.edit_sensitive_fields",
        "followups.view",
        "followups.create",
        "followups.edit",
        "followups.delete",
        "calls.log",
        "calls.view",
        "leads.add_notes",
        "leads.update_status",
        "leads.update_conversion",
        "site_visits.view",
        "site_visits.create",
        "site_visits.edit",
        "site_visits.cancel",
        "sales_performance.view_team",
        "sales_performance.view_all",
        "analytics.view",
        "analytics.campaign.view",
        "analytics.team.view",
        "analytics.personal.view",
        "analytics.organization.view",
        "reports.view",
        "whatsapp.view",
        "whatsapp.view_conversations");
  }

  private static Set<String> salesManagerPermissions() {
    return set(
        "organization.view",
        "users.view",
        "teams.view",
        "leads.view",
        "leads.view_team",
        "leads.view_assigned",
        "leads.create",
        "leads.edit",
        "leads.assign",
        "leads.reassign",
        "leads.view_activity",
        "leads.view_phone",
        "leads.view_email",
        "leads.view_personal_details",
        "leads.view_budget",
        "followups.view",
        "followups.create",
        "followups.edit",
        "calls.log",
        "calls.view",
        "leads.add_notes",
        "leads.update_status",
        "leads.update_conversion",
        "site_visits.view",
        "site_visits.create",
        "site_visits.edit",
        "site_visits.cancel",
        "sales_performance.view_personal",
        "sales_performance.view_team",
        "analytics.view",
        "analytics.team.view",
        "analytics.personal.view",
        "reports.view");
  }

  private static Set<String> salesPermissions() {
    return set(
        "organization.view",
        "leads.view",
        "leads.view_assigned",
        "leads.edit",
        "leads.view_activity",
        "leads.view_phone",
        "leads.view_email",
        "leads.view_personal_details",
        "followups.view",
        "followups.create",
        "followups.edit",
        "calls.log",
        "calls.view",
        "leads.add_notes",
        "leads.update_status",
        "leads.update_conversion",
        "site_visits.view",
        "site_visits.create",
        "site_visits.edit",
        "sales_performance.view_personal",
        "analytics.personal.view");
  }

  private static Set<String> analystPermissions() {
    return set(
        "organization.view",
        "ads.view",
        "ads.view_analytics",
        "analytics.view",
        "analytics.campaign.view",
        "analytics.team.view",
        "analytics.organization.view",
        "analytics.personal.view",
        "reports.view",
        "leads.mask_sensitive_fields",
        "sales_performance.view_team");
  }

  /** Existing manager members keep campaign + lead operations they already had. */
  private static Set<String> legacyManagerPermissions() {
    Set<String> p = new LinkedHashSet<>();
    p.addAll(marketingPermissions());
    p.addAll(salesManagerPermissions());
    p.addAll(
        set(
            "leads.view_all",
            "ads.manage_budget",
            "integrations.view",
            "ad_accounts.view",
            "ad_accounts.connect",
            "ads.publish",
            "ads.pause"));
    return p;
  }
}
