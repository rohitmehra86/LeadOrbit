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
      FROM lo_orgs WHERE id = ? AND deleted_at IS NULL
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
      SELECT COUNT(*) FROM lo_orgs WHERE lower(slug) = lower(?) AND id <> ? AND deleted_at IS NULL
      """, Integer.class, slug, exceptOrgId);
    return count != null && count > 0;
  }

  public void update(String orgId, String name, String slug, String logoUrl, String businessType) {
    jdbc.update("""
      UPDATE lo_orgs SET name = ?, slug = ?, logo_url = ?, business_type = ?
      WHERE id = ? AND deleted_at IS NULL
      """, name, slug, logoUrl, businessType, orgId);
  }

  public boolean softDelete(String orgId, String actorId) {
    int updated = jdbc.update("""
      UPDATE lo_orgs SET deleted_at = CURRENT_TIMESTAMP, deleted_by = ?
      WHERE id = ? AND deleted_at IS NULL
      """, actorId, orgId);
    if (updated == 1) {
      jdbc.update("""
        UPDATE lo_org_invitations
        SET status = 'revoked', revoked_at = CURRENT_TIMESTAMP, updated_at = CURRENT_TIMESTAMP
        WHERE org_id = ? AND status = 'pending'
        """, orgId);
      jdbc.update("""
        UPDATE lo_auth_tokens SET consumed_at = CURRENT_TIMESTAMP
        WHERE org_id = ? AND purpose = 'invite' AND consumed_at IS NULL
        """, orgId);
    }
    return updated == 1;
  }

  public String slugify(String value) {
    String slug = value == null ? "" : value.trim().toLowerCase()
        .replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
    return slug.isBlank() ? "organization" : slug;
  }
}
