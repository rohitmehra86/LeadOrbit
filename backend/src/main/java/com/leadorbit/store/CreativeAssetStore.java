package com.leadorbit.store;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CreativeAssetStore {

  public record Asset(
      String id,
      String orgId,
      String campaignId,
      String propertyId,
      String name,
      String placement,
      String primaryText,
      String headline,
      String description,
      String callToAction,
      String imageUrl,
      String imageStoragePath,
      String mediaKind,
      String videoUrl,
      Integer durationSec,
      String source,
      String status,
      Instant approvedAt,
      String createdBy,
      Instant updatedAt) {}

  public record Version(
      String id,
      String orgId,
      String assetId,
      int versionNum,
      String primaryText,
      String headline,
      String description,
      String callToAction,
      String imageUrl,
      String imageStoragePath,
      String placement,
      String metaJson,
      Instant createdAt) {}

  private final JdbcTemplate jdbc;

  public CreativeAssetStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public Asset create(
      String orgId,
      String userId,
      String campaignId,
      String propertyId,
      String name,
      String placement,
      String primaryText,
      String headline,
      String description,
      String cta,
      String imageUrl,
      String imagePath,
      String source) {
    String id = UUID.randomUUID().toString();
    jdbc.update(
        """
        INSERT INTO lo_creative_assets
          (id, org_id, campaign_id, property_id, name, placement, primary_text, headline, description,
           call_to_action, image_url, image_storage_path, media_kind, source, status, created_by)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'image', ?, 'draft', ?)
        """,
        id,
        orgId,
        blank(campaignId),
        blank(propertyId),
        name,
        placement == null ? "facebook_feed" : placement,
        primaryText,
        headline,
        description,
        cta,
        imageUrl,
        imagePath,
        source,
        userId);
    saveVersion(orgId, id, userId, primaryText, headline, description, cta, imageUrl, imagePath, placement, "{}");
    return find(orgId, id).orElseThrow();
  }

  public Optional<Asset> find(String orgId, String id) {
    List<Asset> rows =
        jdbc.query(
            """
            SELECT id, org_id, campaign_id, property_id, name, placement, primary_text, headline,
                   description, call_to_action, image_url, image_storage_path,
                   media_kind, video_url, duration_sec, source, status,
                   approved_at, created_by, updated_at
            FROM lo_creative_assets WHERE org_id = ? AND id = ?
            """,
            (rs, i) -> mapAsset(rs),
            orgId,
            id);
    return rows.stream().findFirst();
  }

  public List<Asset> list(String orgId, int limit) {
    return listFiltered(orgId, null, null, null, null, limit);
  }

  public List<Asset> listFiltered(
      String orgId,
      String mediaKind,
      String propertyId,
      String campaignId,
      String status,
      int limit) {
    StringBuilder sql =
        new StringBuilder(
            """
            SELECT id, org_id, campaign_id, property_id, name, placement, primary_text, headline,
                   description, call_to_action, image_url, image_storage_path,
                   media_kind, video_url, duration_sec, source, status,
                   approved_at, created_by, updated_at
            FROM lo_creative_assets WHERE org_id = ?
            """);
    java.util.ArrayList<Object> args = new java.util.ArrayList<>();
    args.add(orgId);
    if (mediaKind != null && !mediaKind.isBlank()) {
      sql.append(" AND media_kind = ?");
      args.add(mediaKind.trim());
    }
    if (propertyId != null && !propertyId.isBlank()) {
      sql.append(" AND property_id = ?");
      args.add(propertyId.trim());
    }
    if (campaignId != null && !campaignId.isBlank()) {
      sql.append(" AND campaign_id = ?");
      args.add(campaignId.trim());
    }
    if (status != null && !status.isBlank()) {
      sql.append(" AND status = ?");
      args.add(status.trim());
    }
    sql.append(" ORDER BY updated_at DESC LIMIT ?");
    args.add(Math.min(100, Math.max(1, limit)));
    return jdbc.query(sql.toString(), (rs, i) -> mapAsset(rs), args.toArray());
  }

  public Asset createVideo(
      String orgId,
      String userId,
      String campaignId,
      String propertyId,
      String name,
      String placement,
      String primaryText,
      String headline,
      String description,
      String cta,
      String videoUrl,
      Integer durationSec,
      String source) {
    return createVideo(
        orgId,
        userId,
        campaignId,
        propertyId,
        name,
        placement,
        primaryText,
        headline,
        description,
        cta,
        videoUrl,
        durationSec,
        source,
        "video");
  }

  public Asset createVideo(
      String orgId,
      String userId,
      String campaignId,
      String propertyId,
      String name,
      String placement,
      String primaryText,
      String headline,
      String description,
      String cta,
      String videoUrl,
      Integer durationSec,
      String source,
      String mediaKind) {
    return createVideo(
        orgId,
        userId,
        campaignId,
        propertyId,
        name,
        placement,
        primaryText,
        headline,
        description,
        cta,
        videoUrl,
        durationSec,
        source,
        mediaKind,
        null);
  }

  public Asset createVideo(
      String orgId,
      String userId,
      String campaignId,
      String propertyId,
      String name,
      String placement,
      String primaryText,
      String headline,
      String description,
      String cta,
      String videoUrl,
      Integer durationSec,
      String source,
      String mediaKind,
      String mediaStoragePath) {
    String id = UUID.randomUUID().toString();
    String kind =
        mediaKind == null || mediaKind.isBlank()
            ? "video"
            : mediaKind.trim().toLowerCase();
    jdbc.update(
        """
        INSERT INTO lo_creative_assets
          (id, org_id, campaign_id, property_id, name, placement, primary_text, headline, description,
           call_to_action, media_kind, video_url, duration_sec, source, status, created_by,
           image_storage_path, media_storage_path)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'draft', ?, ?, ?)
        """,
        id,
        orgId,
        blank(campaignId),
        blank(propertyId),
        name,
        placement == null ? "instagram_reels" : placement,
        primaryText,
        headline,
        description,
        cta,
        kind,
        videoUrl,
        durationSec,
        source,
        userId,
        blank(mediaStoragePath),
        blank(mediaStoragePath));
    saveVersion(
        orgId,
        id,
        userId,
        primaryText,
        headline,
        description,
        cta,
        null,
        blank(mediaStoragePath),
        placement,
        "{}");
    return find(orgId, id).orElseThrow();
  }

  /** Persist private storage path for Meta/Wizard export without public URL dependency. */
  public Asset attachMediaStoragePath(String orgId, String id, String storagePath) {
    jdbc.update(
        """
        UPDATE lo_creative_assets
        SET image_storage_path = COALESCE(?, image_storage_path),
            media_storage_path = COALESCE(?, media_storage_path),
            updated_at = CURRENT_TIMESTAMP
        WHERE org_id = ? AND id = ?
        """,
        blank(storagePath),
        blank(storagePath),
        orgId,
        id);
    return find(orgId, id).orElseThrow();
  }

  public Asset attachVideoUrl(String orgId, String id, String videoUrl, Integer durationSec) {
    jdbc.update(
        """
        UPDATE lo_creative_assets
        SET media_kind = 'video', video_url = ?, duration_sec = COALESCE(?, duration_sec),
            updated_at = CURRENT_TIMESTAMP
        WHERE org_id = ? AND id = ?
        """,
        videoUrl,
        durationSec,
        orgId,
        id);
    return find(orgId, id).orElseThrow();
  }

  public Asset updateFields(
      String orgId,
      String id,
      String userId,
      String primaryText,
      String headline,
      String description,
      String cta,
      String imageUrl,
      String imagePath,
      String placement) {
    jdbc.update(
        """
        UPDATE lo_creative_assets SET
          primary_text = ?, headline = ?, description = ?, call_to_action = ?,
          image_url = COALESCE(?, image_url), image_storage_path = COALESCE(?, image_storage_path),
          placement = COALESCE(?, placement), updated_at = now()
        WHERE org_id = ? AND id = ?
        """,
        primaryText,
        headline,
        description,
        cta,
        imageUrl,
        imagePath,
        placement,
        orgId,
        id);
    saveVersion(orgId, id, userId, primaryText, headline, description, cta, imageUrl, imagePath, placement, "{}");
    return find(orgId, id).orElseThrow();
  }

  public Asset approve(String orgId, String id) {
    int n =
        jdbc.update(
            """
            UPDATE lo_creative_assets SET status = 'approved', approved_at = now(), updated_at = now()
            WHERE org_id = ? AND id = ?
            """,
            orgId,
            id);
    if (n == 0) {
      throw new org.springframework.web.server.ResponseStatusException(
          org.springframework.http.HttpStatus.NOT_FOUND, "Asset not found");
    }
    return find(orgId, id).orElseThrow();
  }

  public Asset attachCampaign(String orgId, String id, String campaignId) {
    jdbc.update(
        """
        UPDATE lo_creative_assets SET campaign_id = ?, updated_at = now()
        WHERE org_id = ? AND id = ?
        """,
        campaignId,
        orgId,
        id);
    return find(orgId, id).orElseThrow();
  }

  public List<Version> versions(String orgId, String assetId) {
    return jdbc.query(
        """
        SELECT id, org_id, asset_id, version_num, primary_text, headline, description, call_to_action,
               image_url, image_storage_path, placement, meta_json, created_at
        FROM lo_creative_versions WHERE org_id = ? AND asset_id = ?
        ORDER BY version_num DESC
        """,
        (rs, i) ->
            new Version(
                rs.getString("id"),
                rs.getString("org_id"),
                rs.getString("asset_id"),
                rs.getInt("version_num"),
                rs.getString("primary_text"),
                rs.getString("headline"),
                rs.getString("description"),
                rs.getString("call_to_action"),
                rs.getString("image_url"),
                rs.getString("image_storage_path"),
                rs.getString("placement"),
                rs.getString("meta_json"),
                rs.getTimestamp("created_at").toInstant()),
        orgId,
        assetId);
  }

  public Asset restoreVersion(String orgId, String assetId, String versionId, String userId) {
    List<Version> rows =
        jdbc.query(
            """
            SELECT id, org_id, asset_id, version_num, primary_text, headline, description, call_to_action,
                   image_url, image_storage_path, placement, meta_json, created_at
            FROM lo_creative_versions WHERE org_id = ? AND asset_id = ? AND id = ?
            """,
            (rs, i) ->
                new Version(
                    rs.getString("id"),
                    rs.getString("org_id"),
                    rs.getString("asset_id"),
                    rs.getInt("version_num"),
                    rs.getString("primary_text"),
                    rs.getString("headline"),
                    rs.getString("description"),
                    rs.getString("call_to_action"),
                    rs.getString("image_url"),
                    rs.getString("image_storage_path"),
                    rs.getString("placement"),
                    rs.getString("meta_json"),
                    rs.getTimestamp("created_at").toInstant()),
            orgId,
            assetId,
            versionId);
    if (rows.isEmpty()) {
      throw new IllegalArgumentException("Version not found");
    }
    Version v = rows.get(0);
    return updateFields(
        orgId,
        assetId,
        userId,
        v.primaryText(),
        v.headline(),
        v.description(),
        v.callToAction(),
        v.imageUrl(),
        v.imageStoragePath(),
        v.placement());
  }

  private void saveVersion(
      String orgId,
      String assetId,
      String userId,
      String primaryText,
      String headline,
      String description,
      String cta,
      String imageUrl,
      String imagePath,
      String placement,
      String metaJson) {
    Integer next =
        jdbc.queryForObject(
            "SELECT COALESCE(MAX(version_num), 0) + 1 FROM lo_creative_versions WHERE asset_id = ?",
            Integer.class,
            assetId);
    jdbc.update(
        """
        INSERT INTO lo_creative_versions
          (id, org_id, asset_id, version_num, primary_text, headline, description, call_to_action,
           image_url, image_storage_path, placement, meta_json, created_by)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        UUID.randomUUID().toString(),
        orgId,
        assetId,
        next == null ? 1 : next,
        primaryText,
        headline,
        description,
        cta,
        imageUrl,
        imagePath,
        placement,
        metaJson == null ? "{}" : metaJson,
        userId);
  }

  private Asset mapAsset(java.sql.ResultSet rs) throws java.sql.SQLException {
    Timestamp approved = rs.getTimestamp("approved_at");
    Timestamp updated = rs.getTimestamp("updated_at");
    Integer duration = null;
    try {
      int d = rs.getInt("duration_sec");
      if (!rs.wasNull()) duration = d;
    } catch (java.sql.SQLException ignored) {
      /* older schema */
    }
    String mediaKind = "image";
    String videoUrl = null;
    try {
      mediaKind = rs.getString("media_kind");
      if (mediaKind == null || mediaKind.isBlank()) mediaKind = "image";
      videoUrl = rs.getString("video_url");
    } catch (java.sql.SQLException ignored) {
      /* older schema */
    }
    return new Asset(
        rs.getString("id"),
        rs.getString("org_id"),
        rs.getString("campaign_id"),
        rs.getString("property_id"),
        rs.getString("name"),
        rs.getString("placement"),
        rs.getString("primary_text"),
        rs.getString("headline"),
        rs.getString("description"),
        rs.getString("call_to_action"),
        rs.getString("image_url"),
        rs.getString("image_storage_path"),
        mediaKind,
        videoUrl,
        duration,
        rs.getString("source"),
        rs.getString("status"),
        approved == null ? null : approved.toInstant(),
        rs.getString("created_by"),
        updated == null ? Instant.now() : updated.toInstant());
  }

  private static String blank(String v) {
    return v == null || v.isBlank() ? null : v.trim();
  }
}
