package com.leadorbit.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class OrgRolePublishAccessTest {

  @Test
  void everyMemberCanConnectMetaAndLaunchPausedAds() {
    for (OrgRole role : OrgRole.values()) {
      assertTrue(role.canManageMeta(), role + " should connect Meta");
      assertTrue(role.canLaunchCampaigns(), role + " should publish PAUSED ads");
    }
  }

  @Test
  void onlyManagersAndAboveCanActivateSpend() {
    assertTrue(OrgRole.OWNER.canActivateCampaigns());
    assertTrue(OrgRole.ADMIN.canActivateCampaigns());
    assertTrue(OrgRole.MANAGER.canActivateCampaigns());
    assertFalse(OrgRole.AGENT.canActivateCampaigns());
  }
}
