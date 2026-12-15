package com.leadorbit.store;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AiCreatorStore {

  public record Creator(
      String id,
      String orgId,
      String displayName,
      String profilePhotoUrl,
      String referenceMediaUrl,
      String referenceMediaPath,
      String voiceId,
      String language,
      String description,
      String provider,
      String providerAvatarId,
      String status,
      boolean consentAccepted,
      String consentText,
      Instant consentAt,
      String consentBy,
      Instant consentRevokedAt,
      Instant revokedAt,
      String revokedBy,
      String errorMessage,
      String createdBy,
      Instant updatedAt) {}

  private final JdbcTemplate jdbc;

  public AiCreatorStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public Creator create(
      String orgId,
      String userId,
      String displayName,
      String profilePhotoUrl,
      String referenceMediaUrl,
      String referenceMediaPath,
      String voiceId,
      String language,
      String description,
      boolean consentAccepted,
      String consentText) {
    if (!consentAccepted) {
      throw new IllegalArgumentException("Likeness consent is required to create an AI Creator");
    }
    String id = UUID.randomUUID().toString();
    Instant now = Instant.now();
    jdbc.update(
        """
        INSERT INTO lo_ai_creators
          (id, org_id, display_name, profile_photo_url, reference_media_url, reference_media_path,
           voice_id, language, description, provider, status, consent_accepted, consent_text,
           consent_at, consent_by, created_by, updated_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'heygen', 'pending_provider', TRUE, ?, ?, ?, ?, ?)
        """,
        id,
        orgId,
        displayName,
        blank(profilePhotoUrl),
        blank(referenceMediaUrl),
        blank(referenceMediaPath),
        blank(voiceId),
        language == null || language.isBlank() ? "en" : language,
        blank(description),
        consentText,
        Timestamp.from(now),
        userId,
        userId,
        Timestamp.from(now));
    return find(orgId, id).orElseThrow();
  }

  public Optional<Creator> find(String orgId, String id) {
    List<Creator> rows =
        jdbc.query(
            """
            SELECT id, org_id, display_name, profile_photo_url, reference_media_url, reference_media_path,
                   voice_id, language, description, provider, provider_avatar_id, status,
                   consent_accepted, consent_text, consent_at, consent_by,
                   consent_revoked_at, revoked_at, revoked_by, error_message,
                   created_by, updated_at
            FROM lo_ai_creators WHERE org_id = ? AND id = ?
            """,
            (rs, i) -> map(rs),
            orgId,
            id);
    return rows.stream().findFirst();
  }

  public List<Creator> list(String orgId, int limit) {
    return jdbc.query(
        """
        SELECT id, org_id, display_name, profile_photo_url, reference_media_url, reference_media_path,
               voice_id, language, description, provider, provider_avatar_id, status,
               consent_accepted, consent_text, consent_at, consent_by,
               consent_revoked_at, revoked_at, revoked_by, error_message,
               created_by, updated_at
        FROM lo_ai_creators WHERE org_id = ?
        ORDER BY updated_at DESC LIMIT ?
        """,
        (rs, i) -> map(rs),
        orgId,
        Math.min(100, Math.max(1, limit)));
  }

  public Creator markProvider(
      String orgId, String id, String providerAvatarId, String status, String error) {
    jdbc.update(
        """
        UPDATE lo_ai_creators
        SET provider_avatar_id = ?, status = ?, error_message = ?, updated_at = CURRENT_TIMESTAMP
        WHERE org_id = ? AND id = ?
        """,
        blank(providerAvatarId),
        status,
        blank(error),
        orgId,
        id);
    return find(orgId, id).orElseThrow();
  }

  /**
   * Local revoke with audit fields. Preserves consent_* history; sets consent_revoked_at. Clears
   * provider avatar id after remote delete is attempted by the caller.
   */
  public Creator revoke(String orgId, String id, String revokedBy) {
    Instant now = Instant.now();
    int updated =
        jdbc.update(
            """
            UPDATE lo_ai_creators
            SET status = 'revoked',
                provider_avatar_id = NULL,
                revoked_at = ?,
                revoked_by = ?,
                consent_revoked_at = COALESCE(consent_revoked_at, ?),
                updated_at = ?
            WHERE org_id = ? AND id = ? AND status <> 'revoked'
            """,
            Timestamp.from(now),
            revokedBy,
            Timestamp.from(now),
            Timestamp.from(now),
            orgId,
            id);
    if (updated == 0) {
      // Already revoked or missing — still return current row when present.
      return find(orgId, id)
          .orElseThrow(() -> new IllegalArgumentException("Creator not found"));
    }
    return find(orgId, id).orElseThrow();
  }

  /** Clears reference media URLs after revoke (likeness purge); keeps consent text for audit. */
  public void clearReferenceMedia(String orgId, String id) {
    jdbc.update(
        """
        UPDATE lo_ai_creators
        SET profile_photo_url = NULL, reference_media_url = NULL, reference_media_path = NULL,
            updated_at = CURRENT_TIMESTAMP
        WHERE org_id = ? AND id = ?
        """,
        orgId,
        id);
  }

  private static Creator map(java.sql.ResultSet rs) throws java.sql.SQLException {
    Timestamp consentAt = rs.getTimestamp("consent_at");
    Timestamp consentRevoked = null;
    Timestamp revokedAt = null;
    try {
      consentRevoked = rs.getTimestamp("consent_revoked_at");
    } catch (java.sql.SQLException ignored) {
    }
    try {
      revokedAt = rs.getTimestamp("revoked_at");
    } catch (java.sql.SQLException ignored) {
    }
    String revokedBy = null;
    try {
      revokedBy = rs.getString("revoked_by");
    } catch (java.sql.SQLException ignored) {
    }
    Timestamp updated = rs.getTimestamp("updated_at");
    return new Creator(
        rs.getString("id"),
        rs.getString("org_id"),
        rs.getString("display_name"),
        rs.getString("profile_photo_url"),
        rs.getString("reference_media_url"),
        rs.getString("reference_media_path"),
        rs.getString("voice_id"),
        rs.getString("language"),
        rs.getString("description"),
        rs.getString("provider"),
        rs.getString("provider_avatar_id"),
        rs.getString("status"),
        rs.getBoolean("consent_accepted"),
        rs.getString("consent_text"),
        consentAt == null ? null : consentAt.toInstant(),
        rs.getString("consent_by"),
        consentRevoked == null ? null : consentRevoked.toInstant(),
        revokedAt == null ? null : revokedAt.toInstant(),
        revokedBy,
        rs.getString("error_message"),
        rs.getString("created_by"),
        updated == null ? null : updated.toInstant());
  }

  private static String blank(String s) {
    return s == null || s.isBlank() ? null : s;
  }
}
