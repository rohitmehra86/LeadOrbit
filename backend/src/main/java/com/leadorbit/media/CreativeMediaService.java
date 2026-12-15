package com.leadorbit.media;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/**
 * Customer-uploaded ad creatives (photo / video / video thumbnail).
 *
 * <p>Files go to Supabase Storage when configured. For isolated local development only, a disk
 * fallback ({@code leadorbit.media.local-dir}) is used so the wizard can be exercised without
 * cloud credentials; its files are served through short-lived HMAC-signed URLs, mirroring
 * Supabase signed URLs. Drafts store the asset <em>id</em>, never a URL, because signed URLs
 * expire.
 */
@Service
public class CreativeMediaService {

  public static final String KIND_IMAGE = "image";
  public static final String KIND_VIDEO = "video";
  public static final String KIND_THUMBNAIL = "thumbnail";

  public static final long MAX_IMAGE_BYTES = 15L * 1024 * 1024;
  /**
   * Default video limit. Keep {@code leadorbit.media.video-max-mb} at or below the leadorbit-media
   * bucket's file_size_limit and the Supabase plan cap (50 MB on Free).
   */
  public static final long DEFAULT_VIDEO_MAX_MB = 50;

  /** How long a direct-upload ticket (and Storage's signed upload link) stays usable. */
  static final long DIRECT_UPLOAD_TTL_SECONDS = 2 * 3600;

  private static final Set<String> IMAGE_TYPES = Set.of("image/jpeg", "image/png");
  /** MP4 and iPhone MOV; Meta accepts both for ad videos. */
  private static final Set<String> VIDEO_TYPES = Set.of("video/mp4", "video/quicktime");

  public record MediaAsset(
      String id,
      String orgId,
      String propertyId,
      String path,
      String contentType,
      String kind,
      long sizeBytes,
      String fileName,
      String storageBackend) {}

  private static final org.springframework.jdbc.core.RowMapper<MediaAsset> ASSET_ROW =
      (rs, i) ->
          new MediaAsset(
              rs.getString("id"),
              rs.getString("org_id"),
              rs.getString("property_id"),
              rs.getString("path"),
              rs.getString("content_type"),
              rs.getString("kind"),
              rs.getLong("size_bytes"),
              rs.getString("file_name"),
              rs.getString("storage_backend"));

  private final JdbcTemplate jdbc;
  private final SupabaseStorageService supabase;
  private final String localDir;
  private final byte[] urlSigningKey;
  private final long videoMaxBytes;

  public CreativeMediaService(
      JdbcTemplate jdbc,
      SupabaseStorageService supabase,
      @Value("${leadorbit.media.local-dir:}") String localDir,
      @Value("${leadorbit.jwt.secret}") String jwtSecret,
      @Value("${leadorbit.media.video-max-mb:50}") long videoMaxMb) {
    this.jdbc = jdbc;
    this.supabase = supabase;
    this.localDir = localDir == null ? "" : localDir.trim();
    this.urlSigningKey = sha256(("media-url:" + jwtSecret).getBytes(StandardCharsets.UTF_8));
    this.videoMaxBytes = Math.max(1, videoMaxMb) * 1024 * 1024;
  }

  public long videoMaxBytes() {
    return videoMaxBytes;
  }

  public boolean available() {
    return supabase.configured() || !localDir.isEmpty();
  }

  public Map<String, Object> limits() {
    return Map.of(
        "available", available(),
        "backend", supabase.configured() ? "supabase" : localDir.isEmpty() ? "none" : "local",
        "imageMaxBytes", MAX_IMAGE_BYTES,
        "videoMaxBytes", videoMaxBytes,
        "imageTypes", List.copyOf(IMAGE_TYPES),
        "videoTypes", List.copyOf(VIDEO_TYPES),
        // Browser uploads straight to Storage (no proxy or server size limits in between).
        "directUpload", supabase.configured());
  }

  public MediaAsset store(
      String orgId, String userId, String kind, String propertyId, MultipartFile file)
      throws IOException {
    String k = kind == null ? "" : kind.trim().toLowerCase(Locale.ROOT);
    if (!Set.of(KIND_IMAGE, KIND_VIDEO, KIND_THUMBNAIL).contains(k)) {
      throw bad("kind must be image, video or thumbnail");
    }
    if (file == null || file.isEmpty()) {
      throw bad("Choose a file to upload");
    }
    if (!available()) {
      String problem = supabase.keyProblem();
      throw new ResponseStatusException(
          HttpStatus.SERVICE_UNAVAILABLE,
          problem != null
              ? "Media storage is misconfigured: " + problem
              : "Media storage is not configured (set SUPABASE_URL and SUPABASE_SERVICE_ROLE_KEY).");
    }
    boolean video = KIND_VIDEO.equals(k);
    checkSize(k, file.getSize());
    // Trust the bytes, not the browser-declared type.
    String sniffed = sniffContentType(file);
    checkType(k, sniffed);

    String safeName = safeFileName(file.getOriginalFilename(), sniffed);
    String id = UUID.randomUUID().toString();
    String folder = "creatives/" + k;
    String path;
    String backend;
    if (supabase.configured()) {
      try (InputStream in = file.getInputStream()) {
        SupabaseStorageService.UploadResult r =
            supabase.uploadStream(orgId, folder, safeName, sniffed, in, file.getSize());
        if (!r.ok()) {
          throw storageRejected(r.error(), video);
        }
        path = r.path();
      } catch (ResponseStatusException e) {
        throw e;
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Upload interrupted");
      }
      backend = "supabase";
    } else {
      path = orgId + "/" + folder + "/" + id + "-" + safeName;
      Path target = localRoot().resolve(path).normalize();
      if (!target.startsWith(localRoot())) {
        throw bad("Invalid file name");
      }
      Files.createDirectories(target.getParent());
      try (InputStream in = file.getInputStream()) {
        Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
      }
      backend = "local";
    }

    return insert(
        new MediaAsset(
            id, orgId, blankToNull(propertyId), path, sniffed, k, file.getSize(), safeName, backend),
        userId);
  }

  private MediaAsset insert(MediaAsset a, String userId) {
    jdbc.update(
        """
        INSERT INTO lo_media_assets
          (id, org_id, property_id, path, public_url, content_type, created_by,
           kind, size_bytes, file_name, storage_backend)
        VALUES (?, ?, ?, ?, NULL, ?, ?, ?, ?, ?, ?)
        """,
        a.id(),
        a.orgId(),
        a.propertyId(),
        a.path(),
        a.contentType(),
        userId,
        a.kind(),
        a.sizeBytes(),
        a.fileName(),
        a.storageBackend());
    return a;
  }

  private void checkSize(String kind, long size) {
    boolean video = KIND_VIDEO.equals(kind);
    long max = video ? videoMaxBytes : MAX_IMAGE_BYTES;
    if (size > max) {
      throw new ResponseStatusException(
          HttpStatus.PAYLOAD_TOO_LARGE,
          (video ? "Video" : "Image")
              + " is larger than "
              + (max / (1024 * 1024))
              + " MB. Compress it and try again.");
    }
  }

  private static void checkType(String kind, String contentType) {
    boolean video = KIND_VIDEO.equals(kind);
    Set<String> allowed = video ? VIDEO_TYPES : IMAGE_TYPES;
    if (contentType == null || !allowed.contains(contentType)) {
      throw bad(video ? "Upload an MP4 or MOV video." : "Upload a JPG or PNG image.");
    }
  }

  /** Where the browser PUTs the file, and a signed ticket to finish the upload with. */
  public record DirectUpload(String uploadUrl, String contentType, String ticket, long maxBytes) {}

  /**
   * Step 1 of a direct upload: validates the declared file and returns a one-time Storage upload
   * link. Nothing is recorded until {@link #completeDirectUpload} has checked the real bytes.
   */
  public DirectUpload startDirectUpload(
      String orgId, String kind, String propertyId, String fileName, String contentType, long size) {
    String k = kind == null ? "" : kind.trim().toLowerCase(Locale.ROOT);
    if (!Set.of(KIND_IMAGE, KIND_VIDEO, KIND_THUMBNAIL).contains(k)) {
      throw bad("kind must be image, video or thumbnail");
    }
    if (!supabase.configured()) {
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "Direct upload needs Supabase Storage. Use the regular upload.");
    }
    if (size <= 0) {
      throw bad("Choose a file to upload");
    }
    checkSize(k, size);
    String ct = contentType == null ? "" : contentType.trim().toLowerCase(Locale.ROOT);
    checkType(k, ct);
    String pid = blankToNull(propertyId);
    if (pid != null && !pid.matches("[A-Za-z0-9_-]{1,64}")) {
      throw bad("Invalid property");
    }
    String safeName = safeFileName(fileName, ct);
    String path = SupabaseStorageService.objectPath(orgId, "creatives/" + k, safeName);
    String url =
        supabase
            .createSignedUploadUrl(path)
            .orElseThrow(
                () ->
                    new ResponseStatusException(
                        HttpStatus.BAD_GATEWAY, "Storage didn't accept the upload. Try again."));
    long exp = Instant.now().getEpochSecond() + DIRECT_UPLOAD_TTL_SECONDS;
    String payload =
        String.join("\n", orgId, k, path, ct, safeName, pid == null ? "" : pid, Long.toString(exp));
    String ticket =
        Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8))
            + "."
            + hmac("upload:" + payload);
    return new DirectUpload(url, ct, ticket, KIND_VIDEO.equals(k) ? videoMaxBytes : MAX_IMAGE_BYTES);
  }

  /**
   * Step 2, after the browser's PUT: checks the stored file's real type and size (deleting it if
   * wrong) and records it like a regular upload. Completing the same ticket twice returns the same
   * asset.
   */
  public MediaAsset completeDirectUpload(String orgId, String userId, String ticket)
      throws IOException, InterruptedException {
    String[] f = verifyTicket(orgId, ticket);
    String k = f[1];
    String path = f[2];
    String declared = f[3];
    String safeName = f[4];
    String pid = blankToNull(f[5]);
    Optional<MediaAsset> done =
        jdbc
            .query(
                "SELECT id, org_id, property_id, path, content_type, kind, size_bytes, file_name,"
                    + " storage_backend FROM lo_media_assets WHERE org_id = ? AND path = ?",
                ASSET_ROW,
                orgId,
                path)
            .stream()
            .findFirst();
    if (done.isPresent()) {
      return done.get();
    }
    SupabaseStorageService.ObjectHead head =
        supabase
            .readHead(path, 12)
            .orElseThrow(() -> bad("The upload didn't finish. Try again."));
    String sniffed = sniff(head.head(), head.head().length);
    try {
      checkType(k, sniffed);
      if (head.sizeBytes() > 0) checkSize(k, head.sizeBytes());
    } catch (ResponseStatusException e) {
      supabase.delete(path);
      throw e;
    }
    // Bytes win over the declared type, except MP4 vs MOV (same container family).
    String type =
        sniffed.startsWith("video/") && declared.startsWith("video/") ? declared : sniffed;
    return insert(
        new MediaAsset(
            UUID.randomUUID().toString(),
            orgId,
            pid,
            path,
            type,
            k,
            Math.max(0, head.sizeBytes()),
            safeName,
            "supabase"),
        userId);
  }

  /** Returns [orgId, kind, path, contentType, fileName, propertyId, exp], or throws 400. */
  private String[] verifyTicket(String orgId, String ticket) {
    ResponseStatusException invalid = bad("Upload link expired. Upload the file again.");
    if (ticket == null || ticket.lastIndexOf('.') < 1) throw invalid;
    String enc = ticket.substring(0, ticket.lastIndexOf('.'));
    String sig = ticket.substring(ticket.lastIndexOf('.') + 1);
    String payload;
    try {
      payload = new String(Base64.getUrlDecoder().decode(enc), StandardCharsets.UTF_8);
    } catch (IllegalArgumentException e) {
      throw invalid;
    }
    if (!MessageDigest.isEqual(
        hmac("upload:" + payload).getBytes(StandardCharsets.UTF_8),
        sig.getBytes(StandardCharsets.UTF_8))) {
      throw invalid;
    }
    String[] f = payload.split("\n", -1);
    if (f.length != 7 || !f[0].equals(orgId)) throw invalid;
    long exp;
    try {
      exp = Long.parseLong(f[6]);
    } catch (NumberFormatException e) {
      throw invalid;
    }
    if (exp < Instant.now().getEpochSecond()) throw invalid;
    return f;
  }

  /** Org-scoped lookup: an asset id from another org is indistinguishable from a missing one. */
  public Optional<MediaAsset> find(String orgId, String id) {
    if (orgId == null || id == null || id.isBlank()) {
      return Optional.empty();
    }
    return jdbc
        .query(
            """
            SELECT id, org_id, property_id, path, content_type, kind, size_bytes, file_name,
                   storage_backend
            FROM lo_media_assets WHERE org_id = ? AND id = ?
            """,
            ASSET_ROW,
            orgId,
            id)
        .stream()
        .findFirst();
  }

  public MediaAsset require(String orgId, String id, String... kinds) {
    MediaAsset a =
        find(orgId, id)
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Creative file not found"));
    if (kinds.length > 0 && !List.of(kinds).contains(a.kind())) {
      throw bad("Creative file is a " + a.kind() + ", expected " + String.join(" or ", kinds));
    }
    return a;
  }

  /** Short-lived URL the browser (preview) or Meta (video file_url) can fetch without auth. */
  public String signedUrl(MediaAsset a, int ttlSeconds) {
    if ("local".equals(a.storageBackend())) {
      long exp = Instant.now().getEpochSecond() + Math.max(60, ttlSeconds);
      return "/api/v1/public/media/" + a.id() + "?exp=" + exp + "&sig=" + sign(a.id(), exp);
    }
    return supabase
        .createSignedUrl(a.path(), Math.max(60, ttlSeconds))
        .orElseThrow(
            () ->
                new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY, "Could not create a link for this file"));
  }

  /**
   * Signed links for many assets of one org (drafts list thumbnails): one query, and one
   * Supabase request for all storage-backed files. Returns asset id → URL; unknown ids, other
   * orgs' ids and signing failures are omitted.
   */
  public Map<String, String> signedUrls(String orgId, java.util.Collection<String> ids, int ttlSeconds) {
    Map<String, String> out = new java.util.HashMap<>();
    List<String> wanted = ids.stream().filter(s -> s != null && !s.isBlank()).distinct().toList();
    if (orgId == null || wanted.isEmpty()) {
      return out;
    }
    String marks = String.join(",", java.util.Collections.nCopies(wanted.size(), "?"));
    List<Object> args = new java.util.ArrayList<>();
    args.add(orgId);
    args.addAll(wanted);
    List<MediaAsset> assets =
        jdbc.query(
            "SELECT id, org_id, property_id, path, content_type, kind, size_bytes, file_name,"
                + " storage_backend FROM lo_media_assets WHERE org_id = ? AND id IN ("
                + marks
                + ")",
            ASSET_ROW,
            args.toArray());
    Map<String, String> remoteIdByPath = new java.util.HashMap<>();
    for (MediaAsset a : assets) {
      if ("local".equals(a.storageBackend())) {
        out.put(a.id(), signedUrl(a, ttlSeconds));
      } else if (a.path() != null && !a.path().isBlank()) {
        remoteIdByPath.put(a.path(), a.id());
      }
    }
    supabase
        .createSignedUrls(remoteIdByPath.keySet(), ttlSeconds)
        .forEach((path, url) -> out.put(remoteIdByPath.get(path), url));
    return out;
  }

  public byte[] readBytes(MediaAsset a) throws IOException, InterruptedException {
    if ("local".equals(a.storageBackend())) {
      return Files.readAllBytes(localFile(a));
    }
    return supabase.download(a.path());
  }

  /** Validates a local signed URL and returns the file to stream (local backend only). */
  public Optional<Map.Entry<MediaAsset, Path>> resolveLocalSigned(String id, long exp, String sig) {
    if (localDir.isEmpty() || sig == null || exp < Instant.now().getEpochSecond()) {
      return Optional.empty();
    }
    if (!MessageDigest.isEqual(
        sign(id, exp).getBytes(StandardCharsets.UTF_8), sig.getBytes(StandardCharsets.UTF_8))) {
      return Optional.empty();
    }
    return jdbc
        .query(
            "SELECT org_id FROM lo_media_assets WHERE id = ? AND storage_backend = 'local'",
            (rs, i) -> rs.getString("org_id"),
            id)
        .stream()
        .findFirst()
        .flatMap(org -> find(org, id))
        .map(a -> Map.entry(a, localFile(a)))
        .filter(e -> Files.isRegularFile(e.getValue()));
  }

  private Path localRoot() {
    return Path.of(localDir).toAbsolutePath().normalize();
  }

  private Path localFile(MediaAsset a) {
    Path p = localRoot().resolve(a.path()).normalize();
    if (!p.startsWith(localRoot())) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Creative file not found");
    }
    return p;
  }

  private String sign(String id, long exp) {
    return hmac(id + ":" + exp);
  }

  private String hmac(String data) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(urlSigningKey, "HmacSHA256"));
      byte[] out = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
      return Base64.getUrlEncoder().withoutPadding().encodeToString(out);
    } catch (Exception e) {
      throw new IllegalStateException("HMAC unavailable", e);
    }
  }

  /** Magic-byte sniffing for the formats we accept. */
  static String sniffContentType(MultipartFile file) throws IOException {
    byte[] h = new byte[12];
    int n;
    try (InputStream in = file.getInputStream()) {
      n = in.readNBytes(h, 0, h.length);
    }
    return sniff(h, n);
  }

  static String sniff(byte[] h, int n) {
    if (n >= 3 && (h[0] & 0xFF) == 0xFF && (h[1] & 0xFF) == 0xD8 && (h[2] & 0xFF) == 0xFF) {
      return "image/jpeg";
    }
    if (n >= 8
        && (h[0] & 0xFF) == 0x89
        && h[1] == 'P'
        && h[2] == 'N'
        && h[3] == 'G'
        && h[4] == 0x0D
        && h[5] == 0x0A
        && h[6] == 0x1A
        && h[7] == 0x0A) {
      return "image/png";
    }
    if (n >= 12 && h[4] == 'f' && h[5] == 't' && h[6] == 'y' && h[7] == 'p') {
      String brand = new String(h, 8, 4, StandardCharsets.US_ASCII);
      return "qt  ".equals(brand) ? "video/quicktime" : "video/mp4";
    }
    return null;
  }

  private static String safeFileName(String original, String contentType) {
    String base = original == null ? "" : Path.of(original).getFileName().toString();
    base = base.replaceAll("[^a-zA-Z0-9._-]", "_");
    if (base.length() > 80) {
      base = base.substring(base.length() - 80);
    }
    String ext =
        switch (contentType) {
          case "image/jpeg" -> ".jpg";
          case "image/png" -> ".png";
          case "video/quicktime" -> ".mov";
          default -> ".mp4";
        };
    String lower = base.toLowerCase(Locale.ROOT);
    if (base.isBlank() || base.startsWith(".")) {
      return "creative" + ext;
    }
    if (!(lower.endsWith(ext) || (ext.equals(".jpg") && lower.endsWith(".jpeg")))) {
      return base + ext;
    }
    return base;
  }

  private static byte[] sha256(byte[] in) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(in);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static String blankToNull(String v) {
    return v == null || v.isBlank() ? null : v.trim();
  }

  /** Maps Storage's reason code to a message the customer can act on. */
  static ResponseStatusException storageRejected(String reason, boolean video) {
    if ("too_large".equals(reason)) {
      return new ResponseStatusException(
          HttpStatus.PAYLOAD_TOO_LARGE,
          (video ? "This video" : "This file")
              + " is larger than the storage upload limit. Compress it and try again.");
    }
    if ("type_not_allowed".equals(reason)) {
      return new ResponseStatusException(
          HttpStatus.UNSUPPORTED_MEDIA_TYPE,
          video
              ? "This video format isn't accepted by storage. Export it as MP4 and try again."
              : "This file type isn't accepted by storage. Use JPG or PNG.");
    }
    return new ResponseStatusException(
        HttpStatus.BAD_GATEWAY,
        "Upload to storage failed" + (reason == null ? "" : " (" + reason + ")") + ". Try again.");
  }

  private static ResponseStatusException bad(String msg) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, msg);
  }
}
