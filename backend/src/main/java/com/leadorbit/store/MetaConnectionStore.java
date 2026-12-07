package com.leadorbit.store;

import com.leadorbit.security.TokenCrypto;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class MetaConnectionStore {

  public static final DurationSpec OAUTH_TTL = new DurationSpec(15);

  public record DurationSpec(int minutes) {}

  public record Connection(
      String orgId,
      String accessToken,
      String adAccountId,
      String pageId,
      String pixelId,
      String leadGenFormId,
      Instant tokenExpiresAt,
      String businessId,
      String businessName,
      String igUserId,
      String igUsername,
      String connectedByUserId,
      String tokenKind,
      String scopesJson,
      String connectionLabel,
      String metaUserId,
      String metaUserName) {}

  public record PublicConnection(
      String orgId,
      String businessId,
      String businessName,
      String adAccountId,
      String pageId,
      String igUserId,
      String igUsername,
      String pixelId,
      String leadGenFormId,
      boolean connected,
      Instant tokenExpiresAt,
      String tokenKind,
      boolean demoMode,
      String connectedByUserId,
      String connectionLabel,
      String metaUserId,
      String metaUserName,
      String leadgenSubscriptionStatus,
      String leadgenSubscribedFields,
      Instant leadgenLastAttemptAt,
      Instant leadgenLastSuccessAt,
      String leadgenLastErrorCode,
      String leadgenLastErrorMessage,
      String leadgenRetryStatus,
      boolean pageAccessTokenPresent,
      /** True when ciphertext exists but TOKEN_ENCRYPTION_KEY cannot decrypt it. */
      boolean tokenUnreadable) {}

  public record LeadgenSubscriptionPublic(
      String status,
      String subscribedFields,
      Instant lastAttemptAt,
      Instant lastSuccessAt,
      String lastErrorCode,
      String lastErrorMessage,
      String retryStatus,
      boolean pageAccessTokenPresent) {}

  public record PendingOAuth(
      String nonce,
      String orgId,
      String userId,
      String accessToken,
      String tokenKind,
      Instant createdAt,
      Instant expiresAt,
      Instant consumedAt) {
    public boolean expired(Instant now) {
      return expiresAt != null && now.isAfter(expiresAt);
    }

    public boolean consumed() {
      return consumedAt != null;
    }

    public boolean hasToken() {
      return accessToken != null && !accessToken.isBlank();
    }
  }

  private final JdbcTemplate jdbc;
  private final TokenCrypto crypto;
  private static final SecureRandom SECURE_RANDOM = new SecureRandom();

  public MetaConnectionStore(JdbcTemplate jdbc, TokenCrypto crypto) {
    this.jdbc = jdbc;
    this.crypto = crypto;
  }

  public void upsert(Connection connection) {
    Timestamp expires =
        connection.tokenExpiresAt() == null ? null : Timestamp.from(connection.tokenExpiresAt());
    String sealed = crypto.encrypt(connection.accessToken());
    int updated =
        jdbc.update(
            """
            UPDATE lo_meta_connections SET
              access_token = ?, ad_account_id = ?, page_id = ?, pixel_id = ?,
              lead_gen_form_id = ?, token_expires_at = ?,
              business_id = ?, business_name = ?, ig_user_id = ?, ig_username = ?,
              connected_by_user_id = ?, token_kind = ?, scopes_json = ?, connection_label = ?,
              meta_user_id = ?, meta_user_name = ?,
              updated_at = CURRENT_TIMESTAMP
            WHERE org_id = ?
            """,
            sealed,
            connection.adAccountId(),
            connection.pageId(),
            connection.pixelId(),
            connection.leadGenFormId(),
            expires,
            connection.businessId(),
            connection.businessName(),
            connection.igUserId(),
            connection.igUsername(),
            connection.connectedByUserId(),
            connection.tokenKind(),
            connection.scopesJson(),
            connection.connectionLabel(),
            connection.metaUserId(),
            connection.metaUserName(),
            connection.orgId());
    if (updated == 0) {
      jdbc.update(
          """
          INSERT INTO lo_meta_connections (
            org_id, access_token, ad_account_id, page_id, pixel_id,
            lead_gen_form_id, token_expires_at, business_id, business_name,
            ig_user_id, ig_username, connected_by_user_id, token_kind, scopes_json,
            connection_label, meta_user_id, meta_user_name, updated_at)
          VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
          """,
          connection.orgId(),
          sealed,
          connection.adAccountId(),
          connection.pageId(),
          connection.pixelId(),
          connection.leadGenFormId(),
          expires,
          connection.businessId(),
          connection.businessName(),
          connection.igUserId(),
          connection.igUsername(),
          connection.connectedByUserId(),
          connection.tokenKind(),
          connection.scopesJson(),
          connection.connectionLabel(),
          connection.metaUserId(),
          connection.metaUserName());
    }
  }

  /** Legacy helper used by older call sites. */
  public void upsert(
      String orgId,
      String accessToken,
      String adAccountId,
      String pageId,
      String pixelId,
      String leadGenFormId,
      Instant expiresAt) {
    Connection existing = findSecrets(orgId).orElse(null);
    upsert(
        new Connection(
            orgId,
            accessToken,
            adAccountId,
            pageId,
            pixelId,
            leadGenFormId,
            expiresAt,
            existing == null ? null : existing.businessId(),
            existing == null ? null : existing.businessName(),
            existing == null ? null : existing.igUserId(),
            existing == null ? null : existing.igUsername(),
            existing == null ? null : existing.connectedByUserId(),
            existing == null ? "unknown" : existing.tokenKind(),
            existing == null ? null : existing.scopesJson(),
            existing == null ? null : existing.connectionLabel(),
            existing == null ? null : existing.metaUserId(),
            existing == null ? null : existing.metaUserName()));
  }

  public Optional<Connection> findSecrets(String orgId) {
    return jdbc
        .query(
            """
            SELECT org_id, access_token, ad_account_id, page_id, pixel_id, lead_gen_form_id,
                   token_expires_at, business_id, business_name, ig_user_id, ig_username,
                   connected_by_user_id, token_kind, scopes_json, connection_label,
                   meta_user_id, meta_user_name
            FROM lo_meta_connections WHERE org_id = ?
            """,
            (rs, i) -> mapConnection(rs),
            orgId)
        .stream()
        .findFirst();
  }

  public List<Connection> findByMetaUserId(String metaUserId) {
    if (metaUserId == null || metaUserId.isBlank()) {
      return List.of();
    }
    return jdbc.query(
        """
        SELECT org_id, access_token, ad_account_id, page_id, pixel_id, lead_gen_form_id,
               token_expires_at, business_id, business_name, ig_user_id, ig_username,
               connected_by_user_id, token_kind, scopes_json, connection_label,
               meta_user_id, meta_user_name
        FROM lo_meta_connections WHERE meta_user_id = ?
        """,
        (rs, i) -> mapConnection(rs),
        metaUserId);
  }

  @Transactional
  public int disconnectByMetaUserId(String metaUserId) {
    List<Connection> rows = findByMetaUserId(metaUserId);
    for (Connection c : rows) {
      disconnect(c.orgId());
    }
    return rows.size();
  }

  public record DataDeletionRequest(
      String id,
      String confirmationCode,
      String metaUserId,
      String status,
      int orgsAffected,
      String detail,
      Instant createdAt,
      Instant completedAt) {}

  public DataDeletionRequest createOrGetDeletionRequest(
      String metaUserId, int orgsAffected, String detail) {
    Optional<DataDeletionRequest> existing =
        jdbc
            .query(
                """
                SELECT id, confirmation_code, meta_user_id, status, orgs_affected, detail,
                       created_at, completed_at
                FROM lo_meta_data_deletion_requests
                WHERE meta_user_id = ? AND status IN ('pending', 'completed')
                ORDER BY created_at DESC
                """,
                (rs, i) -> mapDeletion(rs),
                metaUserId)
            .stream()
            .findFirst();
    if (existing.isPresent()) {
      return existing.get();
    }
    String id = UUID.randomUUID().toString();
    String code = "del_" + newNonce().substring(0, 24);
    Instant now = Instant.now();
    jdbc.update(
        """
        INSERT INTO lo_meta_data_deletion_requests
          (id, confirmation_code, meta_user_id, status, orgs_affected, detail, created_at, completed_at)
        VALUES (?, ?, ?, 'completed', ?, ?, ?, ?)
        """,
        id,
        code,
        metaUserId,
        orgsAffected,
        detail,
        Timestamp.from(now),
        Timestamp.from(now));
    return new DataDeletionRequest(
        id, code, metaUserId, "completed", orgsAffected, detail, now, now);
  }

  public Optional<DataDeletionRequest> findDeletionByCode(String confirmationCode) {
    return jdbc
        .query(
            """
            SELECT id, confirmation_code, meta_user_id, status, orgs_affected, detail,
                   created_at, completed_at
            FROM lo_meta_data_deletion_requests WHERE confirmation_code = ?
            """,
            (rs, i) -> mapDeletion(rs),
            confirmationCode)
        .stream()
        .findFirst();
  }

  private Connection mapConnection(java.sql.ResultSet rs) throws java.sql.SQLException {
    return new Connection(
        rs.getString("org_id"),
        crypto.decrypt(rs.getString("access_token")),
        rs.getString("ad_account_id"),
        rs.getString("page_id"),
        rs.getString("pixel_id"),
        rs.getString("lead_gen_form_id"),
        ts(rs.getTimestamp("token_expires_at")),
        rs.getString("business_id"),
        rs.getString("business_name"),
        rs.getString("ig_user_id"),
        rs.getString("ig_username"),
        rs.getString("connected_by_user_id"),
        rs.getString("token_kind"),
        rs.getString("scopes_json"),
        rs.getString("connection_label"),
        rs.getString("meta_user_id"),
        rs.getString("meta_user_name"));
  }

  private static DataDeletionRequest mapDeletion(java.sql.ResultSet rs) throws java.sql.SQLException {
    return new DataDeletionRequest(
        rs.getString("id"),
        rs.getString("confirmation_code"),
        rs.getString("meta_user_id"),
        rs.getString("status"),
        rs.getInt("orgs_affected"),
        rs.getString("detail"),
        ts(rs.getTimestamp("created_at")),
        ts(rs.getTimestamp("completed_at")));
  }

  public boolean hasConnection(String orgId) {
    Integer n =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM lo_meta_connections WHERE org_id = ?", Integer.class, orgId);
    return n != null && n > 0;
  }

  /**
   * Public Meta status for UI. Never fails the page on decrypt errors — a rotated or missing
   * {@code TOKEN_ENCRYPTION_KEY} sets {@code tokenUnreadable} so the customer can reconnect.
   */
  public PublicConnection toPublic(String orgId) {
    return findPublicRow(orgId).orElse(emptyPublic(orgId));
  }

  public Optional<PublicConnection> findPublicRow(String orgId) {
    try {
      return jdbc
          .query(
              """
              SELECT org_id, access_token, ad_account_id, page_id, pixel_id, lead_gen_form_id,
                     token_expires_at, business_id, business_name, ig_user_id, ig_username,
                     connected_by_user_id, token_kind, scopes_json, connection_label,
                     meta_user_id, meta_user_name
              FROM lo_meta_connections WHERE org_id = ?
              """,
              (rs, i) -> {
                String sealed = rs.getString("access_token");
                boolean hasCipher = sealed != null && !sealed.isBlank();
                boolean tokenUnreadable = false;
                boolean demo = false;
                if (hasCipher) {
                  try {
                    String plain = crypto.decrypt(sealed);
                    demo =
                        plain != null
                            && plain.startsWith(com.leadorbit.meta.MetaDemoSupport.TOKEN_PREFIX);
                  } catch (RuntimeException e) {
                    tokenUnreadable = true;
                  }
                }
                LeadgenSubscriptionPublic sub = readLeadgenSubscription(orgId);
                return new PublicConnection(
                    rs.getString("org_id"),
                    rs.getString("business_id"),
                    rs.getString("business_name"),
                    rs.getString("ad_account_id"),
                    rs.getString("page_id"),
                    rs.getString("ig_user_id"),
                    rs.getString("ig_username"),
                    rs.getString("pixel_id"),
                    rs.getString("lead_gen_form_id"),
                    hasCipher && !tokenUnreadable,
                    ts(rs.getTimestamp("token_expires_at")),
                    rs.getString("token_kind"),
                    demo,
                    rs.getString("connected_by_user_id"),
                    rs.getString("connection_label"),
                    rs.getString("meta_user_id"),
                    rs.getString("meta_user_name"),
                    sub.status(),
                    sub.subscribedFields(),
                    sub.lastAttemptAt(),
                    sub.lastSuccessAt(),
                    sub.lastErrorCode(),
                    sub.lastErrorMessage(),
                    sub.retryStatus(),
                    sub.pageAccessTokenPresent(),
                    tokenUnreadable);
              },
              orgId)
          .stream()
          .findFirst();
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  public static PublicConnection emptyPublic(String orgId) {
    return new PublicConnection(
        orgId,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        false,
        null,
        null,
        false,
        null,
        null,
        null,
        null,
        "none",
        null,
        null,
        null,
        null,
        null,
        null,
        false,
        false);
  }

  public void savePageAccessToken(String orgId, String pageId, String pageAccessToken) {
    if (pageId == null || pageId.isBlank()) {
      throw new IllegalArgumentException("pageId required to store Page access token");
    }
    String sealed =
        pageAccessToken == null || pageAccessToken.isBlank()
            ? null
            : crypto.encryptBound(
                pageAccessToken, TokenCrypto.metaPageTokenAad(orgId, pageId));
    jdbc.update(
        """
        UPDATE lo_meta_connections
        SET page_access_token = ?, updated_at = CURRENT_TIMESTAMP
        WHERE org_id = ?
        """,
        sealed,
        orgId);
  }

  public void clearPageAccessToken(String orgId) {
    jdbc.update(
        """
        UPDATE lo_meta_connections
        SET page_access_token = NULL, updated_at = CURRENT_TIMESTAMP
        WHERE org_id = ?
        """,
        orgId);
  }

  public Optional<String> findPageAccessToken(String orgId) {
    try {
      return jdbc
          .query(
              """
              SELECT page_id, page_access_token FROM lo_meta_connections WHERE org_id = ?
              """,
              (rs, i) -> {
                String pageId = rs.getString("page_id");
                String sealed = rs.getString("page_access_token");
                if (sealed == null || sealed.isBlank() || pageId == null || pageId.isBlank()) {
                  return null;
                }
                return crypto.decryptBound(sealed, TokenCrypto.metaPageTokenAad(orgId, pageId));
              },
              orgId)
          .stream()
          .filter(t -> t != null && !t.isBlank())
          .findFirst();
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  public boolean hasPageAccessToken(String orgId) {
    try {
      Integer n =
          jdbc.queryForObject(
              """
              SELECT COUNT(*) FROM lo_meta_connections
              WHERE org_id = ? AND page_access_token IS NOT NULL AND page_access_token <> ''
              """,
              Integer.class,
              orgId);
      return n != null && n > 0;
    } catch (Exception e) {
      return false;
    }
  }

  public void updateLeadgenSubscription(
      String orgId,
      String status,
      String subscribedFields,
      String errorCode,
      String errorMessage,
      String retryStatus,
      boolean success) {
    Timestamp now = Timestamp.from(Instant.now());
    jdbc.update(
        """
        UPDATE lo_meta_connections SET
          leadgen_sub_status = ?,
          leadgen_subscribed_fields = ?,
          leadgen_last_attempt_at = ?,
          leadgen_last_success_at = CASE WHEN ? THEN ? ELSE leadgen_last_success_at END,
          leadgen_last_error_code = ?,
          leadgen_last_error_message = ?,
          leadgen_retry_status = ?,
          updated_at = CURRENT_TIMESTAMP
        WHERE org_id = ?
        """,
        status,
        subscribedFields,
        now,
        success,
        success ? now : null,
        errorCode,
        errorMessage == null
            ? null
            : errorMessage.substring(0, Math.min(errorMessage.length(), 2000)),
        retryStatus,
        orgId);
  }

  public LeadgenSubscriptionPublic readLeadgenSubscription(String orgId) {
    try {
      return jdbc
          .query(
              """
              SELECT leadgen_sub_status, leadgen_subscribed_fields, leadgen_last_attempt_at,
                     leadgen_last_success_at, leadgen_last_error_code, leadgen_last_error_message,
                     leadgen_retry_status, page_access_token
              FROM lo_meta_connections WHERE org_id = ?
              """,
              (rs, i) ->
                  new LeadgenSubscriptionPublic(
                      rs.getString("leadgen_sub_status") == null
                          ? "none"
                          : rs.getString("leadgen_sub_status"),
                      rs.getString("leadgen_subscribed_fields"),
                      ts(rs.getTimestamp("leadgen_last_attempt_at")),
                      ts(rs.getTimestamp("leadgen_last_success_at")),
                      rs.getString("leadgen_last_error_code"),
                      rs.getString("leadgen_last_error_message"),
                      rs.getString("leadgen_retry_status"),
                      rs.getString("page_access_token") != null
                          && !rs.getString("page_access_token").isBlank()),
              orgId)
          .stream()
          .findFirst()
          .orElse(
              new LeadgenSubscriptionPublic(
                  "none", null, null, null, null, null, null, false));
    } catch (Exception e) {
      // Column may be missing on very old H2 fixtures — degrade gracefully.
      return new LeadgenSubscriptionPublic("none", null, null, null, null, null, null, false);
    }
  }

  public void updateLeadAssets(String orgId, String pixelId, String leadGenFormId) {
    Connection existing =
        findSecrets(orgId)
            .orElseThrow(() -> new IllegalStateException("Connect Meta first for this org"));
    upsert(
        new Connection(
            orgId,
            existing.accessToken(),
            existing.adAccountId(),
            existing.pageId(),
            pixelId != null ? pixelId : existing.pixelId(),
            leadGenFormId != null ? leadGenFormId : existing.leadGenFormId(),
            existing.tokenExpiresAt(),
            existing.businessId(),
            existing.businessName(),
            existing.igUserId(),
            existing.igUsername(),
            existing.connectedByUserId(),
            existing.tokenKind(),
            existing.scopesJson(),
            existing.connectionLabel(),
            existing.metaUserId(),
            existing.metaUserName()));
  }

  public void createPending(String nonce, String orgId, String userId) {
    Instant expires = Instant.now().plus(OAUTH_TTL.minutes(), ChronoUnit.MINUTES);
    jdbc.update(
        """
        INSERT INTO lo_meta_oauth_pending
          (nonce, org_id, user_id, access_token, token_kind, expires_at, created_at)
        VALUES (?, ?, ?, ?, 'pending', ?, CURRENT_TIMESTAMP)
        """,
        nonce,
        orgId,
        userId,
        crypto.encrypt(""),
        Timestamp.from(expires));
  }

  /** Demo path: pending already holds a demo token. */
  public void createPendingWithToken(
      String nonce, String orgId, String userId, String accessToken, String tokenKind) {
    Instant expires = Instant.now().plus(OAUTH_TTL.minutes(), ChronoUnit.MINUTES);
    jdbc.update(
        """
        INSERT INTO lo_meta_oauth_pending
          (nonce, org_id, user_id, access_token, token_kind, expires_at, created_at)
        VALUES (?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
        """,
        nonce,
        orgId,
        userId,
        crypto.encrypt(accessToken == null ? "" : accessToken),
        tokenKind,
        Timestamp.from(expires));
  }

  /**
   * Attach exchanged token to an existing pending row without changing initiating user_id.
   * Rejects missing, expired, consumed, or org-mismatched pending rows.
   */
  @Transactional
  public PendingOAuth attachTokenToPending(
      String nonce, String orgId, String accessToken, String tokenKind, Instant tokenExpiresAt) {
    PendingOAuth pending =
        loadPendingRecord(nonce)
            .orElseThrow(() -> new IllegalArgumentException("OAuth session not found"));
    if (!orgId.equals(pending.orgId())) {
      throw new IllegalArgumentException("OAuth session org mismatch");
    }
    Instant now = Instant.now();
    if (pending.expired(now)) {
      throw new IllegalArgumentException("OAuth session expired");
    }
    if (pending.consumed()) {
      throw new IllegalArgumentException("OAuth session already used");
    }
    jdbc.update(
        """
        UPDATE lo_meta_oauth_pending
        SET access_token = ?, token_kind = ?
        WHERE nonce = ? AND org_id = ? AND consumed_at IS NULL
        """,
        crypto.encrypt(accessToken),
        tokenKind,
        nonce,
        orgId);
    // tokenExpiresAt stored on final connection; pending keeps session TTL
    return loadPendingRecord(nonce).orElseThrow();
  }

  public Optional<PendingOAuth> loadPendingRecord(String nonce) {
    return jdbc
        .query(
            """
            SELECT nonce, org_id, user_id, access_token, token_kind, created_at, expires_at, consumed_at
            FROM lo_meta_oauth_pending WHERE nonce = ?
            """,
            (rs, i) ->
                new PendingOAuth(
                    rs.getString("nonce"),
                    rs.getString("org_id"),
                    rs.getString("user_id"),
                    crypto.decrypt(rs.getString("access_token")),
                    rs.getString("token_kind"),
                    ts(rs.getTimestamp("created_at")),
                    ts(rs.getTimestamp("expires_at")),
                    ts(rs.getTimestamp("consumed_at"))),
            nonce)
        .stream()
        .findFirst();
  }

  public Optional<Map<String, String>> loadPending(String nonce) {
    return loadPendingRecord(nonce)
        .filter(p -> !p.expired(Instant.now()))
        .filter(p -> !p.consumed())
        .map(
            p ->
                Map.of(
                    "nonce", p.nonce(),
                    "orgId", p.orgId(),
                    "userId", p.userId(),
                    "accessToken", p.accessToken() == null ? "" : p.accessToken(),
                    "tokenKind", p.tokenKind() == null ? "" : p.tokenKind()));
  }

  public PendingOAuth requireValidPending(String nonce, String orgId) {
    PendingOAuth pending =
        loadPendingRecord(nonce)
            .orElseThrow(() -> new IllegalArgumentException("OAuth session expired"));
    if (!orgId.equals(pending.orgId())) {
      throw new IllegalArgumentException("OAuth session org mismatch");
    }
    Instant now = Instant.now();
    if (pending.expired(now)) {
      throw new IllegalArgumentException("OAuth session expired");
    }
    if (pending.consumed()) {
      throw new IllegalArgumentException("OAuth session already used");
    }
    return pending;
  }

  @Transactional
  public void markPendingConsumed(String nonce, String orgId) {
    int n =
        jdbc.update(
            """
            UPDATE lo_meta_oauth_pending
            SET consumed_at = CURRENT_TIMESTAMP
            WHERE nonce = ? AND org_id = ? AND consumed_at IS NULL
            """,
            nonce,
            orgId);
    if (n == 0) {
      throw new IllegalArgumentException("OAuth session already used or missing");
    }
  }

  public void clearPending(String orgId) {
    jdbc.update("DELETE FROM lo_meta_oauth_pending WHERE org_id = ?", orgId);
  }

  public void disconnect(String orgId) {
    jdbc.update("DELETE FROM lo_meta_connections WHERE org_id = ?", orgId);
    clearPending(orgId);
  }

  /** Cryptographically strong nonce (32 bytes hex). */
  public static String newNonce() {
    byte[] buf = new byte[32];
    SECURE_RANDOM.nextBytes(buf);
    return HexFormat.of().formatHex(buf);
  }

  private static Instant ts(Timestamp t) {
    return t == null ? null : t.toInstant();
  }
}
