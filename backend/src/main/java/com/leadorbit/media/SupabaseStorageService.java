package com.leadorbit.media;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SupabaseStorageService {

  private static final Set<String> ALLOWED =
      Set.of("image/jpeg", "image/png", "image/webp", "application/pdf", "video/mp4");

  public record UploadResult(boolean ok, String path, String publicUrl, String signedUrl, String error) {
    public UploadResult(boolean ok, String path, String publicUrl, String error) {
      this(ok, path, publicUrl, null, error);
    }
  }

  private final ObjectMapper mapper;
  private final String supabaseUrl;
  private final String serviceKey;
  private final String bucket;
  private final boolean preferSignedUrls;

  public SupabaseStorageService(
      ObjectMapper mapper,
      @Value("${leadorbit.supabase.url:}") String supabaseUrl,
      @Value("${leadorbit.supabase.service-role-key:}") String serviceKey,
      @Value("${leadorbit.supabase.storage-bucket:leadorbit-media}") String bucket,
      @Value("${leadorbit.supabase.prefer-signed-urls:true}") boolean preferSignedUrls) {
    this.mapper = mapper;
    this.supabaseUrl = supabaseUrl == null ? "" : supabaseUrl.replaceAll("/$", "");
    this.serviceKey = serviceKey == null ? "" : serviceKey.trim();
    this.bucket = bucket;
    this.preferSignedUrls = preferSignedUrls;
  }

  public boolean configured() {
    return !supabaseUrl.isBlank() && !serviceKey.isBlank() && keyProblem() == null;
  }

  /**
   * Misconfiguration we can detect without a network call. A publishable/anon key in the
   * service-role slot can't write to private buckets or sign URLs, so treat it as unconfigured.
   */
  public String keyProblem() {
    if (serviceKey.startsWith("sb_publishable_")) {
      return "SUPABASE_SERVICE_ROLE_KEY holds a publishable (public) key. Use the secret key"
          + " (sb_secret_...) or the legacy service_role key.";
    }
    return null;
  }

  /**
   * Supabase accepts two key styles. New secret keys ({@code sb_secret_...}) are not JWTs and go
   * only in the {@code apikey} header (the gateway mints the upstream JWT). Legacy service_role
   * keys are JWTs and are also sent as the Bearer token.
   */
  String[] authHeaders() {
    if (serviceKey.startsWith("sb_")) {
      return new String[] {"apikey", serviceKey};
    }
    return new String[] {"apikey", serviceKey, "Authorization", "Bearer " + serviceKey};
  }

  public UploadResult upload(
      String orgId, String folder, String filename, String contentType, byte[] bytes)
      throws Exception {
    if (!configured()) {
      return new UploadResult(
          false, null, null, "SUPABASE_SERVICE_ROLE_KEY / SUPABASE_URL not configured");
    }
    if (bytes == null || bytes.length == 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Empty file");
    }
    if (bytes.length > 15 * 1024 * 1024) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "File exceeds 15MB limit");
    }
    String ct = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
    if (!ALLOWED.contains(ct)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported content type");
    }
    String safeName =
        (filename == null ? "file" : filename).replaceAll("[^a-zA-Z0-9._-]", "_");
    String path = orgId + "/" + folder + "/" + UUID.randomUUID() + "-" + safeName;
    return putObject(path, ct, bytes);
  }

  /**
   * Idempotent org-scoped upload to a deterministic path ({@code orgId/folder/filename}) with
   * {@code x-upsert: true}. Used for video pipeline checkpoints so retries overwrite the same
   * object instead of creating UUID variants.
   */
  public UploadResult uploadFixed(
      String orgId, String folder, String filename, String contentType, byte[] bytes)
      throws Exception {
    if (!configured()) {
      return new UploadResult(
          false, null, null, "SUPABASE_SERVICE_ROLE_KEY / SUPABASE_URL not configured");
    }
    if (orgId == null || orgId.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "orgId required");
    }
    if (bytes == null || bytes.length == 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Empty file");
    }
    // Short Studio clips; allow slightly larger than image uploads for raw Gemini mp4.
    long max = "video/mp4".equalsIgnoreCase(contentType == null ? "" : contentType)
        ? 40L * 1024 * 1024
        : 15L * 1024 * 1024;
    if (bytes.length > max) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "File exceeds size limit");
    }
    String ct = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
    if (!ALLOWED.contains(ct)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported content type");
    }
    String safeFolder =
        (folder == null ? "misc" : folder).replaceAll("[^a-zA-Z0-9._-]", "_");
    String safeName =
        (filename == null ? "file" : filename).replaceAll("[^a-zA-Z0-9._-]", "_");
    String path = orgId.trim() + "/" + safeFolder + "/" + safeName;
    assertOrgPath(orgId.trim(), path);
    return putObject(path, ct, bytes);
  }

  private UploadResult putObject(String path, String contentType, byte[] bytes) throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(
                URI.create(
                    supabaseUrl
                        + "/storage/v1/object/"
                        + bucket
                        + "/"
                        + path))
            .timeout(Duration.ofSeconds(120))
            .headers(authHeaders())
            .header("Content-Type", contentType)
            .header("x-upsert", "true")
            .POST(HttpRequest.BodyPublishers.ofByteArray(bytes))
            .build();
    HttpResponse<String> response =
        HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() >= 300) {
      return new UploadResult(false, null, null, null, "storage_http_" + response.statusCode());
    }
    // Private buckets: never rely on /object/public/ for served URLs when preferSignedUrls.
    if (preferSignedUrls) {
      String signed = createSignedUrl(path, 3600).orElse(null);
      if (signed == null || signed.isBlank()) {
        return new UploadResult(
            false,
            path,
            null,
            null,
            "signed_url_required — ensure the bucket is private and service role can sign");
      }
      return new UploadResult(true, path, signed, signed, null);
    }
    String publicUrl = supabaseUrl + "/storage/v1/object/public/" + bucket + "/" + path;
    return new UploadResult(true, path, publicUrl, null, null);
  }

  public java.util.Optional<String> createSignedUrlForOrg(
      String orgId, String path, int expiresSeconds) {
    assertOrgPath(orgId, path);
    return createSignedUrl(path, expiresSeconds);
  }

  /**
   * Idempotent stream upload from a local file to {@code orgId/folder/filename} without loading the
   * whole file into a {@code byte[]} (critical on 512 MB Free hosts).
   */
  public UploadResult uploadFixedFromFile(
      String orgId, String folder, String filename, String contentType, java.nio.file.Path file)
      throws java.io.IOException, InterruptedException {
    if (!configured()) {
      return new UploadResult(
          false, null, null, "SUPABASE_SERVICE_ROLE_KEY / SUPABASE_URL not configured");
    }
    if (file == null || !java.nio.file.Files.isRegularFile(file)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Upload file missing");
    }
    long size = java.nio.file.Files.size(file);
    long max = "video/mp4".equalsIgnoreCase(contentType == null ? "" : contentType)
        ? 40L * 1024 * 1024
        : 15L * 1024 * 1024;
    if (size <= 0 || size > max) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "File exceeds size limit");
    }
    String safeFolder =
        (folder == null ? "misc" : folder).replaceAll("[^a-zA-Z0-9._-]", "_");
    String safeName =
        (filename == null ? "file" : filename).replaceAll("[^a-zA-Z0-9._-]", "_");
    String path = orgId.trim() + "/" + safeFolder + "/" + safeName;
    assertOrgPath(orgId.trim(), path);
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(URI.create(supabaseUrl + "/storage/v1/object/" + bucket + "/" + path))
            .timeout(Duration.ofSeconds(180))
            .headers(authHeaders())
            .header("Content-Type", contentType == null ? "application/octet-stream" : contentType)
            .header("x-upsert", "true")
            .POST(HttpRequest.BodyPublishers.ofFile(file))
            .build();
    HttpResponse<String> response =
        HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() >= 300) {
      return new UploadResult(
          false, null, null, null, storageRejection(response.statusCode(), response.body()));
    }
    if (preferSignedUrls) {
      String signed = createSignedUrl(path, 3600).orElse(null);
      if (signed == null || signed.isBlank()) {
        return new UploadResult(
            false,
            path,
            null,
            null,
            "signed_url_required — ensure the bucket is private and service role can sign");
      }
      return new UploadResult(true, path, signed, signed, null);
    }
    String publicUrl = supabaseUrl + "/storage/v1/object/public/" + bucket + "/" + path;
    return new UploadResult(true, path, publicUrl, null, null);
  }

  /**
   * Streams an already-validated file to Storage without buffering it in memory (videos can be
   * tens of MB on a small Render instance). Callers own type/size validation.
   */
  public UploadResult uploadStream(
      String orgId,
      String folder,
      String safeName,
      String contentType,
      java.io.InputStream in,
      long sizeBytes)
      throws java.io.IOException, InterruptedException {
    if (!configured()) {
      return new UploadResult(
          false, null, null, "SUPABASE_SERVICE_ROLE_KEY / SUPABASE_URL not configured");
    }
    String path = orgId + "/" + folder + "/" + UUID.randomUUID() + "-" + safeName;
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(URI.create(supabaseUrl + "/storage/v1/object/" + bucket + "/" + path))
            .timeout(Duration.ofSeconds(180))
            .headers(authHeaders())
            .header("Content-Type", contentType)
            .header("x-upsert", "false")
            .POST(
                HttpRequest.BodyPublishers.fromPublisher(
                    HttpRequest.BodyPublishers.ofInputStream(() -> in), sizeBytes))
            .build();
    HttpResponse<String> response =
        HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() >= 300) {
      return new UploadResult(
          false, null, null, null, storageRejection(response.statusCode(), response.body()));
    }
    return new UploadResult(true, path, null, null, null);
  }

  /**
   * Turns Storage's rejection into a stable reason code: {@code too_large}, {@code type_not_allowed}
   * or {@code storage_http_<status>}. Bucket limits (size / MIME list) are configured in Supabase
   * and can be stricter than the app's own limits.
   */
  static String storageRejection(int httpStatus, String body) {
    String b = body == null ? "" : body.toLowerCase(Locale.ROOT);
    if (httpStatus == 413 || b.contains("\"413\"") || b.contains("too large") || b.contains("exceeded the maximum")) {
      return "too_large";
    }
    if (b.contains("mime") || b.contains("not supported") || b.contains("invalid_mime_type")) {
      return "type_not_allowed";
    }
    return "storage_http_" + httpStatus;
  }

  /** Builds the object path the app owns: {@code <org>/<folder>/<uuid>-<name>}. */
  public static String objectPath(String orgId, String folder, String safeName) {
    return orgId + "/" + folder + "/" + UUID.randomUUID() + "-" + safeName;
  }

  /**
   * One-time signed upload link (valid 2 h) so the browser PUTs a large video straight to
   * Storage, skipping the Next proxy and the Render instance. Bucket size and MIME limits still
   * apply. Empty when Storage refuses.
   */
  public java.util.Optional<String> createSignedUploadUrl(String path) {
    if (!configured() || path == null || path.isBlank()) {
      return java.util.Optional.empty();
    }
    try {
      HttpRequest request =
          HttpRequest.newBuilder()
              .uri(URI.create(supabaseUrl + "/storage/v1/object/upload/sign/" + bucket + "/" + path))
              .timeout(Duration.ofSeconds(20))
              .headers(authHeaders())
              .header("Content-Type", "application/json")
              .POST(HttpRequest.BodyPublishers.ofString("{}"))
              .build();
      HttpResponse<String> response =
          HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() >= 300) {
        return java.util.Optional.empty();
      }
      String url = mapper.readTree(response.body()).path("url").asText("");
      return url.isBlank() ? java.util.Optional.empty() : java.util.Optional.of(absoluteStorageUrl(url));
    } catch (Exception e) {
      return java.util.Optional.empty();
    }
  }

  /** Storage returns links relative to {@code /storage/v1}. */
  String absoluteStorageUrl(String url) {
    if (url.startsWith("http")) return url;
    return supabaseUrl + "/storage/v1" + (url.startsWith("/") ? url : "/" + url);
  }

  /** First bytes of an object (for magic-byte checks) and its total size. */
  public record ObjectHead(byte[] head, long sizeBytes) {}

  /**
   * Reads only the first {@code n} bytes of an object with a Range request. Empty when the object
   * does not exist (e.g. the browser never finished the upload).
   */
  public java.util.Optional<ObjectHead> readHead(String path, int n)
      throws java.io.IOException, InterruptedException {
    if (!configured()) {
      throw new IllegalStateException("Supabase Storage not configured");
    }
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(URI.create(supabaseUrl + "/storage/v1/object/" + bucket + "/" + path))
            .timeout(Duration.ofSeconds(30))
            .headers(authHeaders())
            .header("Range", "bytes=0-" + (n - 1))
            .GET()
            .build();
    HttpResponse<java.io.InputStream> response =
        HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofInputStream());
    try (java.io.InputStream in = response.body()) {
      if (response.statusCode() == 400 || response.statusCode() == 404) {
        return java.util.Optional.empty();
      }
      if (response.statusCode() >= 300) {
        throw new IllegalStateException("Storage read failed (HTTP " + response.statusCode() + ")");
      }
      // If Storage ignores Range (200), read just the head and drop the connection.
      byte[] head = in.readNBytes(n);
      long size =
          totalSize(
              response.headers().firstValue("Content-Range").orElse(null),
              response.headers().firstValueAsLong("Content-Length").orElse(-1));
      return java.util.Optional.of(new ObjectHead(head, size));
    }
  }

  /** Total size from {@code Content-Range: bytes 0-15/12345}, else Content-Length (200 reply). */
  static long totalSize(String contentRange, long contentLength) {
    if (contentRange != null) {
      int slash = contentRange.lastIndexOf('/');
      if (slash >= 0) {
        try {
          return Long.parseLong(contentRange.substring(slash + 1).trim());
        } catch (NumberFormatException ignored) {
          // "*" (unknown) falls through
        }
      }
      return -1;
    }
    return contentLength;
  }

  /** Best-effort delete (rejected or abandoned uploads). */
  public boolean delete(String path) {
    if (!configured() || path == null || path.isBlank()) {
      return false;
    }
    try {
      HttpRequest request =
          HttpRequest.newBuilder()
              .uri(URI.create(supabaseUrl + "/storage/v1/object/" + bucket + "/" + path))
              .timeout(Duration.ofSeconds(20))
              .headers(authHeaders())
              .DELETE()
              .build();
      return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding())
              .statusCode()
          < 300;
    } catch (Exception e) {
      return false;
    }
  }

  /**
   * Ensures a storage object path is under {@code orgId/}. Prevents cross-tenant reads when callers
   * pass attacker-controlled paths.
   */
  public void assertOrgPath(String orgId, String path) {
    if (orgId == null || orgId.isBlank() || path == null || path.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid storage path");
    }
    String normalized = path.replace('\\', '/');
    if (normalized.contains("..") || normalized.startsWith("/")) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Invalid storage path");
    }
    if (!normalized.startsWith(orgId + "/")) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cross-tenant media access denied");
    }
  }

  /** Reads an object back (service role), e.g. to hand photo bytes to Meta adimages. */
  public byte[] download(String path) throws java.io.IOException, InterruptedException {
    if (!configured()) {
      throw new IllegalStateException("Supabase Storage not configured");
    }
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(URI.create(supabaseUrl + "/storage/v1/object/" + bucket + "/" + path))
            .timeout(Duration.ofSeconds(60))
            .headers(authHeaders())
            .GET()
            .build();
    HttpResponse<byte[]> response =
        HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofByteArray());
    if (response.statusCode() >= 300) {
      throw new IllegalStateException("Storage download failed (HTTP " + response.statusCode() + ")");
    }
    return response.body();
  }

  /** Org-scoped download — refuses paths outside the org prefix. */
  public byte[] downloadForOrg(String orgId, String path)
      throws java.io.IOException, InterruptedException {
    assertOrgPath(orgId, path);
    return download(path);
  }

  /**
   * Downloads an org object straight to a local file (no full {@code byte[]} copy) for FFmpeg /
   * streaming upload on small hosts.
   */
  public void downloadToFileForOrg(String orgId, String path, java.nio.file.Path dest)
      throws java.io.IOException, InterruptedException {
    assertOrgPath(orgId, path);
    if (!configured()) {
      throw new IllegalStateException("Supabase Storage not configured");
    }
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(URI.create(supabaseUrl + "/storage/v1/object/" + bucket + "/" + path))
            .timeout(Duration.ofSeconds(180))
            .headers(authHeaders())
            .GET()
            .build();
    HttpResponse<java.nio.file.Path> response =
        HttpClient.newHttpClient()
            .send(request, HttpResponse.BodyHandlers.ofFile(dest));
    if (response.statusCode() >= 300) {
      java.nio.file.Files.deleteIfExists(dest);
      throw new IllegalStateException("Storage download failed (HTTP " + response.statusCode() + ")");
    }
  }

  /** Creates a time-limited signed URL. Empty if Storage rejects (e.g. public-only bucket). */
  public java.util.Optional<String> createSignedUrl(String path, int expiresSeconds) {
    if (!configured() || path == null || path.isBlank()) {
      return java.util.Optional.empty();
    }
    try {
      String payload =
          mapper.writeValueAsString(Map.of("expiresIn", Math.max(60, expiresSeconds)));
      HttpRequest request =
          HttpRequest.newBuilder()
              .uri(
                  URI.create(
                      supabaseUrl
                          + "/storage/v1/object/sign/"
                          + bucket
                          + "/"
                          + path))
              .timeout(Duration.ofSeconds(20))
              .headers(authHeaders())
              .header("Content-Type", "application/json")
              .POST(HttpRequest.BodyPublishers.ofString(payload))
              .build();
      HttpResponse<String> response =
          HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() >= 300) {
        return java.util.Optional.empty();
      }
      JsonNode root = mapper.readTree(response.body());
      String signedPath = root.path("signedURL").asText(root.path("signedUrl").asText(""));
      if (signedPath.isBlank()) {
        return java.util.Optional.empty();
      }
      if (signedPath.startsWith("http")) {
        return java.util.Optional.of(signedPath);
      }
      return java.util.Optional.of(supabaseUrl + "/storage/v1" + signedPath);
    } catch (Exception e) {
      return java.util.Optional.empty();
    }
  }

  /**
   * Signs many objects in one request (drafts list thumbnails). Returns path → absolute URL;
   * paths that fail to sign are simply missing from the map.
   */
  public Map<String, String> createSignedUrls(java.util.Collection<String> paths, int expiresSeconds) {
    Map<String, String> out = new java.util.HashMap<>();
    if (!configured() || paths == null || paths.isEmpty()) {
      return out;
    }
    try {
      String payload =
          mapper.writeValueAsString(
              Map.of("expiresIn", Math.max(60, expiresSeconds), "paths", java.util.List.copyOf(paths)));
      HttpRequest request =
          HttpRequest.newBuilder()
              .uri(URI.create(supabaseUrl + "/storage/v1/object/sign/" + bucket))
              .timeout(Duration.ofSeconds(20))
              .headers(authHeaders())
              .header("Content-Type", "application/json")
              .POST(HttpRequest.BodyPublishers.ofString(payload))
              .build();
      HttpResponse<String> response =
          HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() >= 300) {
        return out;
      }
      for (JsonNode n : mapper.readTree(response.body())) {
        String path = n.path("path").asText("");
        String signed = n.path("signedURL").asText(n.path("signedUrl").asText(""));
        if (path.isBlank() || signed.isBlank() || n.hasNonNull("error")) {
          continue;
        }
        out.put(path, signed.startsWith("http") ? signed : supabaseUrl + "/storage/v1" + signed);
      }
    } catch (Exception e) {
      // Thumbnails are cosmetic: the list still renders without them.
    }
    return out;
  }

  public Map<String, Object> status() {
    String problem = keyProblem();
    return Map.of(
        "configured",
        configured(),
        "bucket",
        bucket,
        "preferSignedUrls",
        preferSignedUrls,
        "keyProblem",
        problem == null ? "" : problem);
  }
}
