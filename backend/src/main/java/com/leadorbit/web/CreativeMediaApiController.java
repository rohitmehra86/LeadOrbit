package com.leadorbit.web;

import com.leadorbit.media.CreativeMediaService;
import com.leadorbit.media.CreativeMediaService.MediaAsset;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.security.OrgAccessService.OrgAccess;
import com.leadorbit.store.UserStore;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Upload + link endpoints for the campaign wizard "Upload my photo or video" creative option. */
@RestController
public class CreativeMediaApiController {

  /** Preview links live long enough for a wizard session; drafts re-request on load. */
  static final int PREVIEW_URL_TTL_SECONDS = 3 * 3600;

  private final OrgAccessService access;
  private final CreativeMediaService media;
  private final UserStore users;

  public CreativeMediaApiController(
      OrgAccessService access, CreativeMediaService media, UserStore users) {
    this.access = access;
    this.media = media;
    this.users = users;
  }

  @GetMapping("/api/v1/orgs/{orgId}/creative-media/limits")
  public Map<String, Object> limits(@PathVariable String orgId) {
    access.requireOrgAccess(orgId);
    return media.limits();
  }

  @PostMapping(
      path = "/api/v1/orgs/{orgId}/creative-media",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public Map<String, Object> upload(
      @PathVariable String orgId,
      @RequestParam("file") MultipartFile file,
      @RequestParam("kind") String kind,
      @RequestParam(value = "propertyId", required = false) String propertyId)
      throws Exception {
    OrgAccess oa = access.requireOrgAccess(orgId);
    MediaAsset a = media.store(oa.orgId(), oa.userId(), kind, propertyId, file);
    users.audit(oa.orgId(), oa.userId(), "creative.media.upload", a.kind() + ":" + a.id());
    return toMap(a);
  }

  public record DirectUploadRequest(
      String kind, String fileName, String contentType, Long sizeBytes, String propertyId) {}

  public record CompleteUploadRequest(String ticket) {}

  /**
   * Step 1 of a large upload (videos): returns a one-time Storage link the browser PUTs the file
   * to, so it never passes through the Next proxy or this server.
   */
  @PostMapping("/api/v1/orgs/{orgId}/creative-media/direct-uploads")
  public Map<String, Object> startDirectUpload(
      @PathVariable String orgId, @RequestBody DirectUploadRequest body) {
    OrgAccess oa = access.requireOrgAccess(orgId);
    CreativeMediaService.DirectUpload d =
        media.startDirectUpload(
            oa.orgId(),
            body.kind(),
            body.propertyId(),
            body.fileName(),
            body.contentType(),
            body.sizeBytes() == null ? 0 : body.sizeBytes());
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("uploadUrl", d.uploadUrl());
    out.put("contentType", d.contentType());
    out.put("ticket", d.ticket());
    out.put("maxBytes", d.maxBytes());
    return out;
  }

  /** Step 2: verifies the stored file and records it; same response as a regular upload. */
  @PostMapping("/api/v1/orgs/{orgId}/creative-media/direct-uploads/complete")
  public Map<String, Object> completeDirectUpload(
      @PathVariable String orgId, @RequestBody CompleteUploadRequest body) throws Exception {
    OrgAccess oa = access.requireOrgAccess(orgId);
    MediaAsset a = media.completeDirectUpload(oa.orgId(), oa.userId(), body.ticket());
    users.audit(oa.orgId(), oa.userId(), "creative.media.upload", a.kind() + ":" + a.id());
    return toMap(a);
  }

  @GetMapping("/api/v1/orgs/{orgId}/creative-media/{id}/url")
  public Map<String, Object> url(@PathVariable String orgId, @PathVariable String id) {
    OrgAccess oa = access.requireOrgAccess(orgId);
    return toMap(media.require(oa.orgId(), id));
  }

  /**
   * Local-development file server behind HMAC-signed, expiring links (Supabase serves its own
   * signed URLs in staging/production). Returns 404 for any invalid or expired signature.
   */
  @GetMapping("/api/v1/public/media/{id}")
  public ResponseEntity<Resource> localFile(
      @PathVariable String id,
      @RequestParam(required = false) String exp,
      @RequestParam(required = false) String sig) {
    // Malformed or truncated links look exactly like missing files (no 400/500 oracle).
    long expiry;
    try {
      expiry = Long.parseLong(exp == null ? "" : exp);
    } catch (NumberFormatException e) {
      return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
    }
    if (sig == null || sig.isBlank()) return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
    return media
        .resolveLocalSigned(id, expiry, sig)
        .map(
            e -> {
              Path p = e.getValue();
              return ResponseEntity.ok()
                  .contentType(MediaType.parseMediaType(e.getKey().contentType()))
                  .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS).cachePrivate())
                  .header("X-Content-Type-Options", "nosniff")
                  .<Resource>body(new FileSystemResource(p));
            })
        .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).build());
  }

  private Map<String, Object> toMap(MediaAsset a) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("id", a.id());
    out.put("kind", a.kind());
    out.put("contentType", a.contentType());
    out.put("sizeBytes", a.sizeBytes());
    out.put("fileName", a.fileName() == null ? "" : a.fileName());
    out.put("url", media.signedUrl(a, PREVIEW_URL_TTL_SECONDS));
    out.put("urlExpiresInSeconds", PREVIEW_URL_TTL_SECONDS);
    return out;
  }
}
