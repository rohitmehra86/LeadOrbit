package com.leadorbit.billing;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@ActiveProfiles("local")
@TestPropertySource(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:lo_quota_active;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH"
    })
class QuotaServiceActiveCampaignTest {

  @Autowired QuotaService quotas;
  @Autowired JdbcTemplate jdbc;

  String orgId;

  @BeforeEach
  void seed() {
    orgId = "org-quota-" + UUID.randomUUID();
    jdbc.update("DELETE FROM lo_meta_launch_plans WHERE org_id = ?", orgId);
    jdbc.update("DELETE FROM lo_subscriptions WHERE org_id = ?", orgId);
    // Starter trial via ensureTrial needs plan_starter row (schema seed).
    quotas.snapshot(orgId);
  }

  @Test
  void pausedLaunchPlansDoNotBlockPublish() {
    for (int i = 0; i < 5; i++) {
      insertPlan("paused", "camp_" + i);
    }
    assertDoesNotThrow(() -> quotas.assertCanLaunchCampaign(orgId));
  }

  @Test
  void activeCampaignsConsumeQuota() {
    insertPlan("active", "camp_a");
    insertPlan("ACTIVE", "camp_b");
    insertPlan("active", "camp_c");
    assertThrows(ResponseStatusException.class, () -> quotas.assertCanLaunchCampaign(orgId));
  }

  private void insertPlan(String status, String metaCampaignId) {
    jdbc.update(
        """
        INSERT INTO lo_meta_launch_plans
          (id, org_id, name, meta_campaign_id, status)
        VALUES (?, ?, ?, ?, ?)
        """,
        UUID.randomUUID().toString(),
        orgId,
        "Test " + metaCampaignId,
        metaCampaignId,
        status);
  }
}
