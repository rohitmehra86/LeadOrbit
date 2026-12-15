package com.leadorbit.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class LandingWhatsAppTest {

  @Test
  void normalizesToWaMeDigits() {
    assertEquals("919876543210", LeadStore.normalizeWhatsApp("98765 43210"));
    assertEquals("919876543210", LeadStore.normalizeWhatsApp("098765-43210"));
    assertEquals("919876543210", LeadStore.normalizeWhatsApp("+91 98765 43210"));
    assertEquals("919876543210", LeadStore.normalizeWhatsApp("0091 98765 43210"));
    assertEquals("6581234567", LeadStore.normalizeWhatsApp("+65 8123 4567"));
    assertNull(LeadStore.normalizeWhatsApp("12345"));
    assertNull(LeadStore.normalizeWhatsApp("  "));
    assertNull(LeadStore.normalizeWhatsApp(null));
  }

  private static JdbcTemplate db(String name, boolean withColumn) {
    var ds = new DriverManagerDataSource("jdbc:h2:mem:" + name + ";DB_CLOSE_DELAY=-1", "sa", "");
    var jdbc = new JdbcTemplate(ds);
    jdbc.execute(
        "CREATE TABLE lo_landing_pages (id VARCHAR(64) PRIMARY KEY, org_id VARCHAR(64), campaign_id"
            + " VARCHAR(64), slug VARCHAR(128), title VARCHAR(255), headline VARCHAR(512), body_text"
            + " CLOB, status VARCHAR(32) DEFAULT 'published'"
            + (withColumn ? ", whatsapp_number VARCHAR(32)" : "")
            + ")");
    return jdbc;
  }

  @Test
  void storesAndClearsTheNumber() {
    LeadStore store = new LeadStore(db("wa_with", true));
    var page = store.upsertLandingPage("o1", "c1", "gilco", "Gilco", "H", "B");
    store.setLandingWhatsApp("o1", "gilco", "98765 43210");
    assertEquals("919876543210", store.findLandingWhatsApp("o1", page.id()).orElseThrow());
    // Another org can't read it.
    assertTrue(store.findLandingWhatsApp("o2", page.id()).isEmpty());
    store.setLandingWhatsApp("o1", "gilco", "");
    assertTrue(store.findLandingWhatsApp("o1", page.id()).isEmpty());
  }

  @Test
  void databaseWithoutTheColumnStillWorks() {
    LeadStore store = new LeadStore(db("wa_without", false));
    var page = store.upsertLandingPage("o1", "c1", "gilco", "Gilco", "H", "B");
    store.setLandingWhatsApp("o1", "gilco", "98765 43210"); // no exception
    assertTrue(store.findLandingWhatsApp("o1", page.id()).isEmpty());
  }
}
