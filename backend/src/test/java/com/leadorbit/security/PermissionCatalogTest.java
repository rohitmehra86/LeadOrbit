package com.leadorbit.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PermissionCatalogTest {

  @Test
  void catalogContainsRequiredModules() {
    assertTrue(PermissionCatalog.known("leads.export"));
    assertTrue(PermissionCatalog.known("ads.publish"));
    assertTrue(PermissionCatalog.known("whatsapp.send_messages"));
    assertTrue(PermissionCatalog.known("organization.transfer_ownership"));
    assertEquals(RoleTemplates.SALES, RoleTemplates.fromLegacyRole("agent"));
    assertEquals(RoleTemplates.LEGACY_MANAGER, RoleTemplates.fromLegacyRole("manager"));
    assertEquals(DataScope.ASSIGNED_ONLY, RoleTemplates.defaultLeadScope(RoleTemplates.SALES));
    assertEquals(DataScope.ASSIGNED_TEAM, RoleTemplates.defaultLeadScope(RoleTemplates.SALES_MANAGER));
  }
}
