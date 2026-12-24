package com.leadorbit.web;

import com.leadorbit.media.SupabaseStorageService;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.UserStore;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class MediaApiController {

  private final OrgAccessService access;
  private final com.leadorbit.security.AuthorizationService authz;
  private final SupabaseStorageService storage;
  private final UserStore users;
  private final JdbcTemplate jdbc;

  public MediaApiController(
      OrgAccessService access,
      com.leadorbit.security.AuthorizationService authz,
      SupabaseStorageService storage,
      UserStore users,
      JdbcTemplate jdbc) {
    this.access = access;
    this.authz = authz;
    this.storage = storage;
    this.users = users;
    this.jdbc = jdbc;
  }

  @PostMapping("/api/v1/orgs/{orgId}/media/upload")
  public Map<String, Object> upload(
      @PathVariable String orgId, @RequestBody Map<String, String> body) throws Exception {
    String userId = authz.requirePermission(orgId, "ads.manage_creatives").userId();
    String filename = body.getOrDefault("filename", "upload.bin");
    String contentType = body.getOrDefault("contentType", "application/octet-stream");
    String folder = body.getOrDefault("folder", "general");
    String propertyId = body.get("propertyId");
    String b64 = body.get("dataBase64");
    if (b64 == null || b64.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "dataBase64 required");
    }
    // Strip data URL prefix if present.
    int comma = b64.indexOf(',');
    if (b64.startsWith("data:") && comma > 0) {
      b64 = b64.substring(comma + 1);
    }
    byte[] bytes = Base64.getDecoder().decode(b64);
    var result = storage.upload(orgId, folder, filename, contentType, bytes);
    if (!result.ok()) {
      throw new ResponseStatusException(
          HttpStatus.SERVICE_UNAVAILABLE,
          result.error() == null ? "Storage upload failed" : result.error());
    }
    try {
      jdbc.update(
          """
          INSERT INTO lo_media_assets
            (id, org_id, property_id, path, public_url, content_type, created_by)
          VALUES (?, ?, ?, ?, ?, ?, ?)
          """,
          UUID.randomUUID().toString(),
          orgId,
          propertyId,
          result.path(),
          result.publicUrl(),
          contentType,
          userId);
    } catch (Exception ignored) {
    }
    users.audit(orgId, userId, "media.upload", result.path());
    return Map.of(
        "ok",
        true,
        "path",
        result.path(),
        "url",
        result.publicUrl(),
        "storage",
        storage.status());
  }
}
