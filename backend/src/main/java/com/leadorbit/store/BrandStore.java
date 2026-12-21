package com.leadorbit.store;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Brand kit per org: the dealer's name, phone and logo shown on every ad. */
@Repository
public class BrandStore {

  private static final Logger log = LoggerFactory.getLogger(BrandStore.class);

  /**
   * @param logoData PNG/JPEG/WebP data URL, or null for no logo
   */
  public record Brand(String businessName, String phone, boolean showPhone, String logoData) {
    public static final Brand EMPTY = new Brand(null, null, true, null);
  }

  private final JdbcTemplate jdbc;

  public BrandStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * The org's brand kit, or {@link Brand#EMPTY}. A database without the table yet (migration not
   * applied) reads as empty so ad making keeps working.
   */
  public Brand get(String orgId) {
    try {
      List<Brand> rows =
          jdbc.query(
              "SELECT business_name, phone, show_phone, logo_data FROM lo_org_brand WHERE org_id = ?",
              (rs, i) ->
                  new Brand(
                      rs.getString("business_name"),
                      rs.getString("phone"),
                      rs.getBoolean("show_phone"),
                      rs.getString("logo_data")),
              orgId);
      return rows.isEmpty() ? Brand.EMPTY : rows.get(0);
    } catch (DataAccessException e) {
      log.warn("brand kit unreadable for org {}: {}", orgId, e.getMostSpecificCause().getMessage());
      return Brand.EMPTY;
    }
  }

  public void save(String orgId, Brand b, String userId) {
    int updated =
        jdbc.update(
            """
            UPDATE lo_org_brand SET business_name = ?, phone = ?, show_phone = ?, logo_data = ?,
              updated_by = ?, updated_at = CURRENT_TIMESTAMP
            WHERE org_id = ?
            """,
            b.businessName(),
            b.phone(),
            b.showPhone(),
            b.logoData(),
            userId,
            orgId);
    if (updated == 0) {
      jdbc.update(
          """
          INSERT INTO lo_org_brand (org_id, business_name, phone, show_phone, logo_data, updated_by)
          VALUES (?, ?, ?, ?, ?, ?)
          """,
          orgId,
          b.businessName(),
          b.phone(),
          b.showPhone(),
          b.logoData(),
          userId);
    }
  }
}
