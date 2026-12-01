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

  public record UploadResult(boolean ok, String path, String publicUrl, String error) {}

  private final ObjectMapper mapper;
  private final String supabaseUrl;
  private final String serviceKey;
  private final String bucket;

  public SupabaseStorageService(
      ObjectMapper mapper,
      @Value("${leadorbit.supabase.url:}") String supabaseUrl,
      @Value("${leadorbit.supabase.service-role-key:}") String serviceKey,
      @Value("${leadorbit.supabase.storage-bucket:leadorbit-media}") String bucket) {
    this.mapper = mapper;
    this.supabaseUrl = supabaseUrl == null ? "" : supabaseUrl.replaceAll("/$", "");
    this.serviceKey = serviceKey == null ? "" : serviceKey.trim();
    this.bucket = bucket;
  }

  public boolean configured() {
    return !supabaseUrl.isBlank() && !serviceKey.isBlank();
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
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(
                URI.create(
                    supabaseUrl
                        + "/storage/v1/object/"
                        + bucket
                        + "/"
                        + path))
            .timeout(Duration.ofSeconds(60))
            .header("Authorization", "Bearer " + serviceKey)
            .header("apikey", serviceKey)
            .header("Content-Type", ct)
            .header("x-upsert", "true")
            .POST(HttpRequest.BodyPublishers.ofByteArray(bytes))
            .build();
    HttpResponse<String> response =
        HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() >= 300) {
      return new UploadResult(false, null, null, "storage_http_" + response.statusCode());
    }
    String publicUrl = supabaseUrl + "/storage/v1/object/public/" + bucket + "/" + path;
    return new UploadResult(true, path, publicUrl, null);
  }

  public Map<String, Object> status() {
    return Map.of("configured", configured(), "bucket", bucket);
  }
}
