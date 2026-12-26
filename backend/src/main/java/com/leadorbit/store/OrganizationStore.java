package com.leadorbit.store;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class OrganizationStore {
  private final JdbcTemplate jdbc;
  public OrganizationStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  public Optional<Map<String, Object>> find(String orgId) {
    return jdbc.query("""
      SELECT id, name, slug, logo_url, business_type
      FROM lo_orgs WHERE id = ?
      """, (rs, i) -> {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", rs.getString("id"));
        out.put("name", rs.getString("name"));
        out.put("slug", rs.getString("slug"));
        out.put("logoUrl", rs.getString("logo_url"));
        out.put("businessType", rs.getString("business_type"));
        return out;
      }, orgId).stream().findFirst();
  }

  public boolean slugInUse(String slug, String exceptOrgId) {
    Integer count = jdbc.queryForObject("""
      SELECT COUNT(*) FROM lo_orgs WHERE lower(slug) = lower(?) AND id <> ?
      """, Integer.class, slug, exceptOrgId);
    return count != null && count > 0;
  }

  public void update(String orgId, String name, String slug, String logoUrl, String businessType) {
    jdbc.update("""
      UPDATE lo_orgs SET name = ?, slug = ?, logo_url = ?, business_type = ?
      WHERE id = ?
      """, name, slug, logoUrl, businessType, orgId);
  }

  public String slugify(String value) {
    String slug = value == null ? "" : value.trim().toLowerCase()
        .replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
    return slug.isBlank() ? "organization" : slug;
  }
}
