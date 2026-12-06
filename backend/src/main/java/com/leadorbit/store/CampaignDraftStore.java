package com.leadorbit.store;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CampaignDraftStore {

  public record CampaignDraft(
      String id,
      String orgId,
      String userId,
      String propertyId,
      String title,
      int step,
      String briefJson,
      String audienceJson,
      String creativeJson,
      String status,
      Instant updatedAt) {}

  private final JdbcTemplate jdbc;

  public CampaignDraftStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public CampaignDraft upsert(
      String orgId,
      String userId,
      String draftId,
      String propertyId,
      String title,
      int step,
      String briefJson,
      String audienceJson,
      String creativeJson) {
    String id = draftId == null || draftId.isBlank() ? UUID.randomUUID().toString() : draftId;
    Optional<CampaignDraft> existing = find(orgId, userId, id);
    if (existing.isEmpty()) {
      jdbc.update(
          """
          INSERT INTO lo_campaign_drafts
            (id, org_id, user_id, property_id, title, step, brief_json, audience_json, creative_json)
          VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          id,
          orgId,
          userId,
          blankToNull(propertyId),
          title,
          step,
          nullToEmptyObj(briefJson),
          nullToEmptyFc(audienceJson),
          nullToEmptyObj(creativeJson));
    } else {
      jdbc.update(
          """
          UPDATE lo_campaign_drafts SET
            property_id = ?, title = ?, step = ?, brief_json = ?, audience_json = ?,
            creative_json = ?, updated_at = now()
          WHERE org_id = ? AND user_id = ? AND id = ?
          """,
          blankToNull(propertyId),
          title,
          step,
          nullToEmptyObj(briefJson),
          nullToEmptyFc(audienceJson),
          nullToEmptyObj(creativeJson),
          orgId,
          userId,
          id);
    }
    return find(orgId, userId, id).orElseThrow();
  }

  public Optional<CampaignDraft> find(String orgId, String userId, String id) {
    List<CampaignDraft> rows =
        jdbc.query(
            """
            SELECT id, org_id, user_id, property_id, title, step, brief_json, audience_json,
                   creative_json, status, updated_at
            FROM lo_campaign_drafts WHERE org_id = ? AND user_id = ? AND id = ?
            """,
            (rs, i) -> map(rs),
            orgId,
            userId,
            id);
    return rows.stream().findFirst();
  }

  public Optional<CampaignDraft> latest(String orgId, String userId) {
    List<CampaignDraft> rows =
        jdbc.query(
            """
            SELECT id, org_id, user_id, property_id, title, step, brief_json, audience_json,
                   creative_json, status, updated_at
            FROM lo_campaign_drafts
            WHERE org_id = ? AND user_id = ? AND status = 'draft'
            ORDER BY updated_at DESC LIMIT 1
            """,
            (rs, i) -> map(rs),
            orgId,
            userId);
    return rows.stream().findFirst();
  }

  private CampaignDraft map(java.sql.ResultSet rs) throws java.sql.SQLException {
    Timestamp u = rs.getTimestamp("updated_at");
    return new CampaignDraft(
        rs.getString("id"),
        rs.getString("org_id"),
        rs.getString("user_id"),
        rs.getString("property_id"),
        rs.getString("title"),
        rs.getInt("step"),
        rs.getString("brief_json"),
        rs.getString("audience_json"),
        rs.getString("creative_json"),
        rs.getString("status"),
        u == null ? Instant.now() : u.toInstant());
  }

  private static String blankToNull(String v) {
    return v == null || v.isBlank() ? null : v.trim();
  }

  private static String nullToEmptyObj(String v) {
    return v == null || v.isBlank() ? "{}" : v;
  }

  private static String nullToEmptyFc(String v) {
    return v == null || v.isBlank() ? "{\"type\":\"FeatureCollection\",\"features\":[]}" : v;
  }
}
