package com.leadorbit.store;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PropertyStore {

  public record Property(
      String id,
      String orgId,
      String name,
      String location,
      String priceLabel,
      String description,
      String imageUrl,
      String status,
      String createdAt) {}

  private final JdbcTemplate jdbc;

  public PropertyStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public Property create(
      String orgId,
      String name,
      String location,
      String priceLabel,
      String description,
      String imageUrl) {
    String id = UUID.randomUUID().toString();
    jdbc.update(
        """
        INSERT INTO lo_properties
          (id, org_id, name, location, price_label, description, image_url, status)
        VALUES (?, ?, ?, ?, ?, ?, ?, 'active')
        """,
        id,
        orgId,
        name,
        location,
        priceLabel,
        description,
        imageUrl);
    return find(orgId, id).orElseThrow();
  }

  public Optional<Property> find(String orgId, String id) {
    return jdbc
        .query(
            """
            SELECT id, org_id, name, location, price_label, description, image_url, status,
                   CAST(created_at AS VARCHAR) AS created_at
            FROM lo_properties WHERE org_id = ? AND id = ?
            """,
            (rs, i) -> map(rs),
            orgId,
            id)
        .stream()
        .findFirst();
  }

  public List<Property> list(String orgId) {
    return jdbc.query(
        """
        SELECT id, org_id, name, location, price_label, description, image_url, status,
               CAST(created_at AS VARCHAR) AS created_at
        FROM lo_properties WHERE org_id = ? ORDER BY created_at DESC
        """,
        (rs, i) -> map(rs),
        orgId);
  }

  public Property update(
      String orgId,
      String id,
      String name,
      String location,
      String priceLabel,
      String description,
      String imageUrl,
      String status) {
    jdbc.update(
        """
        UPDATE lo_properties
        SET name = ?, location = ?, price_label = ?, description = ?, image_url = ?, status = ?
        WHERE org_id = ? AND id = ?
        """,
        name,
        location,
        priceLabel,
        description,
        imageUrl,
        status == null ? "active" : status,
        orgId,
        id);
    return find(orgId, id).orElseThrow();
  }

  public boolean delete(String orgId, String id) {
    return jdbc.update("DELETE FROM lo_properties WHERE org_id = ? AND id = ?", orgId, id) > 0;
  }

  private static Property map(java.sql.ResultSet rs) throws java.sql.SQLException {
    return new Property(
        rs.getString("id"),
        rs.getString("org_id"),
        rs.getString("name"),
        rs.getString("location"),
        rs.getString("price_label"),
        rs.getString("description"),
        rs.getString("image_url"),
        rs.getString("status"),
        rs.getString("created_at"));
  }
}
