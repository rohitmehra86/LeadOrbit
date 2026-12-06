package com.leadorbit.store;

import java.util.List;
import java.util.Locale;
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
      String propertyType,
      String location,
      String addressLine,
      String priceLabel,
      String description,
      String imageUrl,
      String status,
      Integer bedrooms,
      Integer bathrooms,
      String areaLabel,
      String amenities,
      String developerName,
      String reraNumber,
      String projectStatus,
      String brochureUrl,
      String videoUrl,
      String photosJson,
      String documentsJson,
      String createdAt) {}

  private final JdbcTemplate jdbc;

  public PropertyStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public Property create(
      String orgId,
      String name,
      String propertyType,
      String location,
      String addressLine,
      String priceLabel,
      String description,
      String imageUrl,
      Integer bedrooms,
      Integer bathrooms,
      String areaLabel,
      String amenities,
      String developerName,
      String reraNumber,
      String projectStatus,
      String brochureUrl,
      String videoUrl,
      String photosJson,
      String documentsJson) {
    String id = UUID.randomUUID().toString();
    String type = normalizeType(propertyType);
    jdbc.update(
        """
        INSERT INTO lo_properties
          (id, org_id, name, property_type, category, location, address_line, price_label, description,
           image_url, status, bedrooms, bathrooms, area_label, amenities, amenities_json,
           developer_name, builder_name, rera_number, project_status, brochure_url, video_url,
           photos_json, documents_json)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'active', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        id,
        orgId,
        name,
        type,
        type,
        location,
        addressLine,
        priceLabel,
        description,
        imageUrl,
        bedrooms,
        bathrooms,
        areaLabel,
        amenities,
        amenities,
        developerName,
        developerName,
        blankToNull(reraNumber),
        projectStatus,
        brochureUrl,
        videoUrl,
        photosJson,
        documentsJson);
    return find(orgId, id).orElseThrow();
  }

  public Optional<Property> find(String orgId, String id) {
    return jdbc
        .query(
            """
            SELECT id, org_id, name,
                   COALESCE(property_type, category) AS property_type,
                   location, address_line, price_label, description, image_url, status,
                   bedrooms, bathrooms, area_label,
                   COALESCE(amenities_json, amenities) AS amenities,
                   COALESCE(developer_name, builder_name) AS developer_name,
                   rera_number, project_status, brochure_url, video_url,
                   photos_json, documents_json,
                   created_at::text AS created_at
            FROM lo_properties WHERE org_id = ? AND id = ?
            """,
            (rs, i) -> map(rs),
            orgId,
            id)
        .stream()
        .findFirst();
  }

  public List<Property> list(String orgId, String q, String status, String propertyType) {
    String query = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
    String st = status == null || status.isBlank() ? null : status.trim();
    String pt =
        propertyType == null || propertyType.isBlank() ? null : normalizeType(propertyType);

    StringBuilder sql = new StringBuilder(
        """
        SELECT id, org_id, name,
               COALESCE(property_type, category) AS property_type,
               location, address_line, price_label, description, image_url, status,
               bedrooms, bathrooms, area_label,
               COALESCE(amenities_json, amenities) AS amenities,
               COALESCE(developer_name, builder_name) AS developer_name,
               rera_number, project_status, brochure_url, video_url,
               photos_json, documents_json,
               created_at::text AS created_at
        FROM lo_properties
        WHERE org_id = ?
        """);
    java.util.ArrayList<Object> args = new java.util.ArrayList<>();
    args.add(orgId);
    if (st != null) {
      sql.append(" AND status = ?");
      args.add(st);
    }
    if (pt != null) {
      sql.append(" AND COALESCE(property_type, category) = ?");
      args.add(pt);
    }
    if (!query.isEmpty()) {
      sql.append(
          """
           AND (
             lower(coalesce(name,'')) LIKE ?
             OR lower(coalesce(location,'')) LIKE ?
             OR lower(coalesce(address_line,'')) LIKE ?
           )
          """);
      String like = "%" + query + "%";
      args.add(like);
      args.add(like);
      args.add(like);
    }
    sql.append(" ORDER BY created_at DESC");
    return jdbc.query(sql.toString(), (rs, i) -> map(rs), args.toArray());
  }

  public List<Property> list(String orgId) {
    return list(orgId, null, null, null);
  }

  public Property update(
      String orgId,
      String id,
      String name,
      String propertyType,
      String location,
      String addressLine,
      String priceLabel,
      String description,
      String imageUrl,
      String status,
      Integer bedrooms,
      Integer bathrooms,
      String areaLabel,
      String amenities,
      String developerName,
      String reraNumber,
      String projectStatus,
      String brochureUrl,
      String videoUrl,
      String photosJson,
      String documentsJson) {
    String type = normalizeType(propertyType);
    jdbc.update(
        """
        UPDATE lo_properties SET
          name = ?, property_type = ?, category = ?, location = ?, address_line = ?,
          price_label = ?, description = ?, image_url = ?, status = ?,
          bedrooms = ?, bathrooms = ?, area_label = ?, amenities = ?, amenities_json = ?,
          developer_name = ?, builder_name = ?, rera_number = ?, project_status = ?,
          brochure_url = ?, video_url = ?, photos_json = ?, documents_json = ?,
          updated_at = CURRENT_TIMESTAMP
        WHERE org_id = ? AND id = ?
        """,
        name,
        type,
        type,
        location,
        addressLine,
        priceLabel,
        description,
        imageUrl,
        status == null || status.isBlank() ? "active" : status,
        bedrooms,
        bathrooms,
        areaLabel,
        amenities,
        amenities,
        developerName,
        developerName,
        blankToNull(reraNumber),
        projectStatus,
        brochureUrl,
        videoUrl,
        photosJson,
        documentsJson,
        orgId,
        id);
    return find(orgId, id).orElseThrow();
  }

  public boolean archive(String orgId, String id) {
    return jdbc.update(
            "UPDATE lo_properties SET status = 'archived', updated_at = CURRENT_TIMESTAMP WHERE org_id = ? AND id = ?",
            orgId,
            id)
        > 0;
  }

  public boolean delete(String orgId, String id) {
    return jdbc.update("DELETE FROM lo_properties WHERE org_id = ? AND id = ?", orgId, id) > 0;
  }

  private static Property map(java.sql.ResultSet rs) throws java.sql.SQLException {
    Integer beds = (Integer) rs.getObject("bedrooms");
    Integer baths = (Integer) rs.getObject("bathrooms");
    return new Property(
        rs.getString("id"),
        rs.getString("org_id"),
        rs.getString("name"),
        rs.getString("property_type"),
        rs.getString("location"),
        rs.getString("address_line"),
        rs.getString("price_label"),
        rs.getString("description"),
        rs.getString("image_url"),
        rs.getString("status"),
        beds,
        baths,
        rs.getString("area_label"),
        rs.getString("amenities"),
        rs.getString("developer_name"),
        rs.getString("rera_number"),
        rs.getString("project_status"),
        rs.getString("brochure_url"),
        rs.getString("video_url"),
        rs.getString("photos_json"),
        rs.getString("documents_json"),
        rs.getString("created_at"));
  }

  private static String normalizeType(String propertyType) {
    if (propertyType == null || propertyType.isBlank()) return "residential";
    String t = propertyType.trim().toLowerCase(Locale.ROOT);
    if (t.startsWith("comm")) return "commercial";
    return "residential";
  }

  private static String blankToNull(String v) {
    return v == null || v.isBlank() ? null : v.trim();
  }
}
