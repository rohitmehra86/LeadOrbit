package com.leadorbit.store;

import com.leadorbit.security.TokenCrypto;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AiCredentialStore {

  public record AiCredential(
      String id,
      String orgId,
      String userId,
      String scope,
      String provider,
      String label,
      String defaultModel,
      String baseUrl,
      boolean enabled,
      Instant lastTestedAt,
      Boolean lastTestOk,
      Instant createdAt) {}

  public record PublicCredential(
      String id,
      String scope,
      String provider,
      String label,
      String defaultModel,
      String baseUrl,
      boolean enabled,
      Instant lastTestedAt,
      Boolean lastTestOk,
      String maskedKey) {}

  private final JdbcTemplate jdbc;
  private final TokenCrypto crypto;

  public AiCredentialStore(JdbcTemplate jdbc, TokenCrypto crypto) {
    this.jdbc = jdbc;
    this.crypto = crypto;
  }

  public PublicCredential create(
      String orgId,
      String userId,
      String scope,
      String provider,
      String label,
      String apiKey,
      String baseUrl,
      String defaultModel) {
    String id = UUID.randomUUID().toString();
    String enc = crypto.encrypt(apiKey);
    String last4 = last4(apiKey);
    jdbc.update(
        """
        INSERT INTO lo_ai_credentials
          (id, org_id, user_id, scope, provider, label, api_key_enc, base_url, default_model, enabled, key_last4)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, true, ?)
        """,
        id,
        orgId,
        "personal".equals(scope) ? userId : null,
        scope,
        provider,
        label,
        enc,
        blankToNull(baseUrl),
        blankToNull(defaultModel),
        last4);
    return toPublic(find(orgId, id).orElseThrow(), null);
  }

  public List<PublicCredential> listForOrg(String orgId, String userId) {
    return jdbc
        .query(
            """
            SELECT id, org_id, user_id, scope, provider, label, api_key_enc, base_url, default_model,
                   enabled, last_tested_at, last_test_ok, created_at
            FROM lo_ai_credentials
            WHERE org_id = ?
              AND enabled = true
              AND (scope = 'organization' OR (scope = 'personal' AND user_id = ?))
            ORDER BY scope DESC, created_at DESC
            """,
            (rs, i) -> mapRow(rs),
            orgId,
            userId)
        .stream()
        .map(c -> toPublic(c, null))
        .toList();
  }

  public Optional<AiCredential> find(String orgId, String id) {
    List<AiCredential> rows =
        jdbc.query(
            """
            SELECT id, org_id, user_id, scope, provider, label, api_key_enc, base_url, default_model,
                   enabled, last_tested_at, last_test_ok, created_at
            FROM lo_ai_credentials WHERE org_id = ? AND id = ?
            """,
            (rs, i) -> mapRow(rs),
            orgId,
            id);
    return rows.stream().findFirst();
  }

  public Optional<String> decryptKey(String orgId, String id) {
    return find(orgId, id).map(c -> crypto.decrypt(loadEnc(orgId, id)));
  }

  private String loadEnc(String orgId, String id) {
    return jdbc.queryForObject(
        "SELECT api_key_enc FROM lo_ai_credentials WHERE org_id = ? AND id = ?",
        String.class,
        orgId,
        id);
  }

  public record ResolvedKey(String apiKey, String scope, String credentialId, String defaultModel) {}

  /** Personal first, then org default for provider, else empty. */
  public Optional<String> resolveApiKey(String orgId, String userId, String provider) {
    return resolveKeyWithScope(orgId, userId, provider).map(ResolvedKey::apiKey);
  }

  public Optional<ResolvedKey> resolveKeyWithScope(String orgId, String userId, String provider) {
    List<AiCredential> personal =
        jdbc.query(
            """
            SELECT id, org_id, user_id, scope, provider, label, api_key_enc, base_url, default_model,
                   enabled, last_tested_at, last_test_ok, created_at
            FROM lo_ai_credentials
            WHERE org_id = ? AND user_id = ? AND scope = 'personal' AND provider = ? AND enabled = true
            ORDER BY created_at DESC LIMIT 1
            """,
            (rs, i) -> mapRow(rs),
            orgId,
            userId,
            provider);
    if (!personal.isEmpty()) {
      AiCredential c = personal.get(0);
      String key = crypto.decrypt(loadEnc(orgId, c.id()));
      if (key != null && !key.isBlank()) {
        return Optional.of(new ResolvedKey(key, "personal", c.id(), c.defaultModel()));
      }
    }
    List<AiCredential> org =
        jdbc.query(
            """
            SELECT id, org_id, user_id, scope, provider, label, api_key_enc, base_url, default_model,
                   enabled, last_tested_at, last_test_ok, created_at
            FROM lo_ai_credentials
            WHERE org_id = ? AND scope = 'organization' AND provider = ? AND enabled = true
            ORDER BY created_at DESC LIMIT 1
            """,
            (rs, i) -> mapRow(rs),
            orgId,
            provider);
    if (!org.isEmpty()) {
      AiCredential c = org.get(0);
      String key = crypto.decrypt(loadEnc(orgId, c.id()));
      if (key != null && !key.isBlank()) {
        return Optional.of(new ResolvedKey(key, "organization", c.id(), c.defaultModel()));
      }
    }
    return Optional.empty();
  }

  public Optional<java.util.Map<String, Object>> findCapability(String provider, String modelId) {
    List<java.util.Map<String, Object>> rows =
        jdbc.query(
            """
            SELECT provider, model_id, display_name, text_generation, vision, image_generation,
                   image_editing, structured_outputs
            FROM lo_ai_model_capabilities
            WHERE provider = ? AND model_id = ?
            """,
            (rs, i) -> {
              java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
              m.put("provider", rs.getString("provider"));
              m.put("modelId", rs.getString("model_id"));
              m.put("displayName", rs.getString("display_name"));
              m.put("textGeneration", rs.getBoolean("text_generation"));
              m.put("vision", rs.getBoolean("vision"));
              m.put("imageGeneration", rs.getBoolean("image_generation"));
              m.put("imageEditing", rs.getBoolean("image_editing"));
              m.put("structuredOutputs", rs.getBoolean("structured_outputs"));
              return m;
            },
            provider,
            modelId);
    return rows.stream().findFirst();
  }

  public boolean supportsCapability(String provider, String modelId, String capability) {
    return findCapability(provider, modelId)
        .map(
            m ->
                switch (capability) {
                  case "image_generation" -> Boolean.TRUE.equals(m.get("imageGeneration"));
                  case "image_editing" -> Boolean.TRUE.equals(m.get("imageEditing"));
                  case "vision" -> Boolean.TRUE.equals(m.get("vision"));
                  case "text_generation" -> Boolean.TRUE.equals(m.get("textGeneration"));
                  default -> false;
                })
        .orElse(false);
  }

  public void markTest(String orgId, String id, boolean ok) {
    jdbc.update(
        """
        UPDATE lo_ai_credentials
        SET last_tested_at = now(), last_test_ok = ?, updated_at = now()
        WHERE org_id = ? AND id = ?
        """,
        ok,
        orgId,
        id);
  }

  public void delete(String orgId, String id) {
    jdbc.update("DELETE FROM lo_ai_credentials WHERE org_id = ? AND id = ?", orgId, id);
  }

  public List<java.util.Map<String, Object>> listCapabilities() {
    return jdbc.query(
        """
        SELECT provider, model_id, display_name, text_generation, vision, image_generation,
               image_editing, structured_outputs
        FROM lo_ai_model_capabilities
        ORDER BY provider, display_name
        """,
        (rs, i) -> {
          java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
          m.put("provider", rs.getString("provider"));
          m.put("modelId", rs.getString("model_id"));
          m.put("displayName", rs.getString("display_name"));
          m.put("textGeneration", rs.getBoolean("text_generation"));
          m.put("vision", rs.getBoolean("vision"));
          m.put("imageGeneration", rs.getBoolean("image_generation"));
          m.put("imageEditing", rs.getBoolean("image_editing"));
          m.put("structuredOutputs", rs.getBoolean("structured_outputs"));
          return m;
        });
  }

  private AiCredential mapRow(java.sql.ResultSet rs) throws java.sql.SQLException {
    Timestamp tested = rs.getTimestamp("last_tested_at");
    Timestamp created = rs.getTimestamp("created_at");
    boolean testOkNull = rs.getObject("last_test_ok") == null;
    return new AiCredential(
        rs.getString("id"),
        rs.getString("org_id"),
        rs.getString("user_id"),
        rs.getString("scope"),
        rs.getString("provider"),
        rs.getString("label"),
        rs.getString("default_model"),
        rs.getString("base_url"),
        rs.getBoolean("enabled"),
        tested == null ? null : tested.toInstant(),
        testOkNull ? null : rs.getBoolean("last_test_ok"),
        created == null ? Instant.now() : created.toInstant());
  }

  private PublicCredential toPublic(AiCredential c, String rawKeyHint) {
    // Never decrypt ciphertext for listing — use stored last4 only.
    String masked = "••••••••";
    String last4 = loadLast4(c.orgId(), c.id());
    if (last4 != null && !last4.isBlank()) {
      masked = "••••" + last4;
    } else if (rawKeyHint != null && rawKeyHint.length() > 4) {
      masked = "••••" + rawKeyHint.substring(rawKeyHint.length() - 4);
    }
    return new PublicCredential(
        c.id(),
        c.scope(),
        c.provider(),
        c.label(),
        c.defaultModel(),
        c.baseUrl(),
        c.enabled(),
        c.lastTestedAt(),
        c.lastTestOk(),
        masked);
  }

  private String loadLast4(String orgId, String id) {
    try {
      return jdbc.queryForObject(
          "SELECT key_last4 FROM lo_ai_credentials WHERE org_id = ? AND id = ?",
          String.class,
          orgId,
          id);
    } catch (Exception e) {
      return null;
    }
  }

  private static String last4(String apiKey) {
    if (apiKey == null || apiKey.length() < 4) return "";
    return apiKey.substring(apiKey.length() - 4);
  }

  private static String blankToNull(String v) {
    if (v == null || v.isBlank()) return null;
    return v.trim();
  }
}
