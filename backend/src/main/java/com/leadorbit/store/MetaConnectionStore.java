package com.leadorbit.store;

import com.leadorbit.security.TokenCrypto;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class MetaConnectionStore {

  public record Connection(
      String orgId,
      String accessToken,
      String adAccountId,
      String pageId,
      String pixelId,
      String leadGenFormId,
      Instant tokenExpiresAt) {}

  public record PublicConnection(
      String orgId,
      String adAccountId,
      String pageId,
      String pixelId,
      String leadGenFormId,
      boolean connected,
      Instant tokenExpiresAt) {}

  private final JdbcTemplate jdbc;
  private final TokenCrypto crypto;

  public MetaConnectionStore(JdbcTemplate jdbc, TokenCrypto crypto) {
    this.jdbc = jdbc;
    this.crypto = crypto;
  }

  public void upsert(
      String orgId,
      String accessToken,
      String adAccountId,
      String pageId,
      String pixelId,
      String leadGenFormId,
      Instant expiresAt) {
    Timestamp expires = expiresAt == null ? null : Timestamp.from(expiresAt);
    String sealed = crypto.encrypt(accessToken);
    int updated =
        jdbc.update(
            """
            UPDATE lo_meta_connections SET
              access_token = ?, ad_account_id = ?, page_id = ?, pixel_id = ?,
              lead_gen_form_id = ?, token_expires_at = ?, updated_at = CURRENT_TIMESTAMP
            WHERE org_id = ?
            """,
            sealed,
            adAccountId,
            pageId,
            pixelId,
            leadGenFormId,
            expires,
            orgId);
    if (updated == 0) {
      jdbc.update(
          """
          INSERT INTO lo_meta_connections (
            org_id, access_token, ad_account_id, page_id, pixel_id,
            lead_gen_form_id, token_expires_at, updated_at)
          VALUES (?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
          """,
          orgId,
          sealed,
          adAccountId,
          pageId,
          pixelId,
          leadGenFormId,
          expires);
    }
  }

  public Optional<Connection> findSecrets(String orgId) {
    return jdbc
        .query(
            """
            SELECT org_id, access_token, ad_account_id, page_id, pixel_id, lead_gen_form_id, token_expires_at
            FROM lo_meta_connections WHERE org_id = ?
            """,
            (rs, i) ->
                new Connection(
                    rs.getString("org_id"),
                    crypto.decrypt(rs.getString("access_token")),
                    rs.getString("ad_account_id"),
                    rs.getString("page_id"),
                    rs.getString("pixel_id"),
                    rs.getString("lead_gen_form_id"),
                    rs.getTimestamp("token_expires_at") == null
                        ? null
                        : rs.getTimestamp("token_expires_at").toInstant()),
            orgId)
        .stream()
        .findFirst();
  }

  public PublicConnection toPublic(String orgId) {
    return findSecrets(orgId)
        .map(
            c ->
                new PublicConnection(
                    c.orgId(),
                    c.adAccountId(),
                    c.pageId(),
                    c.pixelId(),
                    c.leadGenFormId(),
                    c.accessToken() != null && !c.accessToken().isBlank(),
                    c.tokenExpiresAt()))
        .orElse(new PublicConnection(orgId, null, null, null, null, false, null));
  }

  public void updateLeadAssets(String orgId, String pixelId, String leadGenFormId) {
    Connection existing =
        findSecrets(orgId)
            .orElseThrow(() -> new IllegalStateException("Connect Meta first for this org"));
    upsert(
        orgId,
        existing.accessToken(),
        existing.adAccountId(),
        existing.pageId(),
        pixelId != null ? pixelId : existing.pixelId(),
        leadGenFormId != null ? leadGenFormId : existing.leadGenFormId(),
        existing.tokenExpiresAt());
  }

  public void savePending(String nonce, String orgId, String userId, String accessToken) {
    String sealed = crypto.encrypt(accessToken == null ? "" : accessToken);
    int updated =
        jdbc.update(
            """
            UPDATE lo_meta_oauth_pending
            SET org_id = ?, user_id = ?, access_token = ?, created_at = CURRENT_TIMESTAMP
            WHERE nonce = ?
            """,
            orgId,
            userId,
            sealed,
            nonce);
    if (updated == 0) {
      jdbc.update(
          """
          INSERT INTO lo_meta_oauth_pending (nonce, org_id, user_id, access_token, created_at)
          VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP)
          """,
          nonce,
          orgId,
          userId,
          sealed);
    }
  }

  public Optional<Map<String, String>> loadPending(String nonce) {
    return jdbc
        .query(
            "SELECT nonce, org_id, user_id, access_token FROM lo_meta_oauth_pending WHERE nonce = ?",
            (rs, i) ->
                Map.of(
                    "nonce",
                    rs.getString("nonce"),
                    "orgId",
                    rs.getString("org_id"),
                    "userId",
                    rs.getString("user_id"),
                    "accessToken",
                    crypto.decrypt(rs.getString("access_token"))),
            nonce)
        .stream()
        .findFirst();
  }

  public void clearPending(String orgId) {
    jdbc.update("DELETE FROM lo_meta_oauth_pending WHERE org_id = ?", orgId);
  }

  public void disconnect(String orgId) {
    jdbc.update("DELETE FROM lo_meta_connections WHERE org_id = ?", orgId);
  }

  public static String newNonce() {
    return UUID.randomUUID().toString().replace("-", "");
  }
}
