package com.leadorbit.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.leadorbit.web.BrandApiController;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class BrandStoreTest {

  private JdbcTemplate jdbc;
  private BrandStore store;

  @BeforeEach
  void setUp() {
    DriverManagerDataSource ds =
        new DriverManagerDataSource(
            "jdbc:h2:mem:brand" + System.nanoTime() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE", "sa", "");
    jdbc = new JdbcTemplate(ds);
    jdbc.execute(
        """
        CREATE TABLE lo_org_brand (
          org_id VARCHAR(64) PRIMARY KEY, business_name VARCHAR(80), phone VARCHAR(32),
          show_phone BOOLEAN DEFAULT TRUE NOT NULL, logo_data CLOB, updated_by VARCHAR(64),
          updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)
        """);
    store = new BrandStore(jdbc);
  }

  @Test
  void savesAndUpdatesTheBrandKit() {
    assertThat(store.get("org1")).isEqualTo(BrandStore.Brand.EMPTY);
    store.save("org1", new BrandStore.Brand("Raj Property", "+91 98765 43210", true, null), "u1");
    assertThat(store.get("org1").businessName()).isEqualTo("Raj Property");

    store.save("org1", new BrandStore.Brand("Raj Realty", null, false, "data:image/png;base64,AAAA"), "u1");
    BrandStore.Brand b = store.get("org1");
    assertThat(b).isEqualTo(new BrandStore.Brand("Raj Realty", null, false, "data:image/png;base64,AAAA"));
    assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM lo_org_brand", Integer.class)).isEqualTo(1);
  }

  @Test
  void readsAsEmptyWhenTheTableIsMissing() {
    jdbc.execute("DROP TABLE lo_org_brand");
    assertThat(store.get("org1")).isEqualTo(BrandStore.Brand.EMPTY);
  }

  @Test
  void validatesInput() {
    Map<String, Object> body = new HashMap<>();
    body.put("businessName", "  Raj Property  ");
    body.put("phone", "+91 98765-43210");
    body.put("showPhone", false);
    body.put("logoData", "data:image/png;base64,iVBORw0KGgo=");
    BrandStore.Brand b = BrandApiController.parse(body);
    assertThat(b).isEqualTo(new BrandStore.Brand("Raj Property", "+91 98765-43210", false, "data:image/png;base64,iVBORw0KGgo="));

    assertThatThrownBy(() -> BrandApiController.parse(Map.of("phone", "call me")))
        .hasMessageContaining("digits");
    assertThatThrownBy(() -> BrandApiController.parse(Map.of("logoData", "data:image/svg+xml;base64,PHN2Zz4=")))
        .hasMessageContaining("PNG");
    assertThatThrownBy(() -> BrandApiController.parse(Map.of("logoData", "https://example.com/logo.png")))
        .hasMessageContaining("PNG");
    assertThat(BrandApiController.parse(Map.of()).showPhone()).isTrue();
  }
}
