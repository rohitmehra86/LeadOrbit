package com.leadorbit.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Leads → talked to → site visits → deals per campaign, from CRM stages and stage history. */
class LeadFunnelTest {

  @Test
  void countsSiteVisitsEvenWhenTheLeadWasLostLater() {
    var jdbc =
        new JdbcTemplate(
            new DriverManagerDataSource("jdbc:h2:mem:funnel_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", ""));
    jdbc.execute(
        "CREATE TABLE lo_leads (id VARCHAR(64) PRIMARY KEY, org_id VARCHAR(64) NOT NULL, campaign_id VARCHAR(64),"
            + " stage VARCHAR(32) DEFAULT 'new', meta_leadgen_id VARCHAR(128))");
    jdbc.execute(
        "CREATE TABLE lo_lead_activities (id VARCHAR(64) PRIMARY KEY, org_id VARCHAR(64) NOT NULL,"
            + " lead_id VARCHAR(64) NOT NULL, user_id VARCHAR(64), activity_type VARCHAR(64) NOT NULL, body CLOB,"
            + " created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
    String[][] rows = {
      {"l1", "c1", "new", null},
      {"l2", "c1", "contacted", null},
      {"l3", "c1", "site_visit", "fb123"},
      {"l4", "c1", "won", null},
      {"l5", "c1", "lost", null},
      {"l6", "c2", "new", null},
      {"l7", null, "won", null},
    };
    for (String[] r : rows) {
      jdbc.update(
          "INSERT INTO lo_leads (id, org_id, campaign_id, stage, meta_leadgen_id) VALUES (?, 'o1', ?, ?, ?)",
          r[0], r[1], r[2], r[3]);
    }
    LeadStore store = new LeadStore(jdbc);
    // l5 visited the site before it was lost.
    store.addActivity("o1", "l5", null, "stage_change", "Stage qualified \u2192 site_visit");
    store.addActivity("o1", "l5", null, "stage_change", "Stage site_visit \u2192 lost");
    // A note mentioning a site visit is not a stage change.
    store.addActivity("o1", "l2", null, "note", "Stage x \u2192 site_visit");

    var funnel = store.funnelByCampaign("o1");
    assertEquals(new LeadStore.Funnel(5, 4, 3, 1), funnel.get("c1"));
    assertEquals(new LeadStore.Funnel(1, 0, 0, 0), funnel.get("c2"));
    assertEquals(2, funnel.size());

    assertEquals("fb123", store.findMetaLeadgenId("o1", "l3").orElseThrow());
    assertTrue(store.findMetaLeadgenId("o1", "l1").isEmpty());
  }
}
