package com.leadorbit.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** A deleted campaign disappears from lists and counts but keeps its record (leads still point to it). */
class LaunchPlanDeleteTest {

  @Test
  void deletedCampaignsAreHiddenButKept() {
    var jdbc =
        new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:plan_delete;DB_CLOSE_DELAY=-1", "sa", ""));
    jdbc.execute(
        "CREATE TABLE lo_meta_launch_plans (id VARCHAR(64) PRIMARY KEY, org_id VARCHAR(64) NOT NULL,"
            + " local_campaign_id VARCHAR(64), name VARCHAR(255) NOT NULL, geo VARCHAR(255),"
            + " budget_amount DECIMAL(12, 2), currency VARCHAR(8), primary_text CLOB, headline VARCHAR(512),"
            + " landing_page_url VARCHAR(1024), meta_campaign_id VARCHAR(64), meta_adset_id VARCHAR(64),"
            + " meta_ad_id VARCHAR(64), status VARCHAR(64) DEFAULT 'draft',"
            + " created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
    LeadStore store = new LeadStore(jdbc);
    store.saveLaunchPlan(Map.of("orgId", "o1", "name", "Keep", "metaCampaignId", "c1", "status", "active"));
    store.saveLaunchPlan(Map.of("orgId", "o1", "name", "Remove", "metaCampaignId", "c2", "status", "active"));

    assertTrue(store.updateLaunchPlanStatus("o1", "c2", "deleted"));

    assertEquals(1, store.listLaunchPlans("o1").size());
    assertEquals("c1", store.listLaunchPlans("o1").get(0).metaCampaignId());
    assertEquals(1, store.countLaunchPlans("o1"));
    assertEquals("deleted", store.findLaunchPlan("o1", "c2").orElseThrow().get("status"));
  }
}
