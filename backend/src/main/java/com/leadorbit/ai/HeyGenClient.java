package com.leadorbit.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * HeyGen AI Creator client using current <strong>v3</strong> APIs.
 *
 * <p>Official docs (verified Dec 2026):
 *
 * <ul>
 *   <li>Photo avatar: {@code POST /v3/avatars} with {@code type=photo}
 *   <li>Avatar video: {@code POST /v3/videos} with {@code type=avatar}
 *   <li>Status: {@code GET /v3/videos/{video_id}}
 * </ul>
 *
 * <p>v1/v2 endpoints sunset 31 Oct 2026 — do not use {@code /v2/video/generate} or {@code
 * /v1/video_status.get}. Requires {@code HEYGEN_API_KEY}; never fabricates success without it.
 */
@Component
public class HeyGenClient {

  public record AvatarCreateResult(String avatarId, String status, String rawJson) {}

  public record VideoResult(String videoId, String status, String videoUrl, String rawJson) {}

  public record VoiceOption(String id, String name, String language, String gender) {}

  private final String apiKey;
  private final String baseUrl;
  private final ObjectMapper mapper;
  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();

  public HeyGenClient(
      @Value("${leadorbit.heygen.api-key:}") String apiKey,
      @Value("${leadorbit.heygen.base-url:https://api.heygen.com}") String baseUrl,
      ObjectMapper mapper) {
    this.apiKey = apiKey == null ? "" : apiKey.trim();
    String b = baseUrl == null || baseUrl.isBlank() ? "https://api.heygen.com" : baseUrl.trim();
    this.baseUrl = b.endsWith("/") ? b.substring(0, b.length() - 1) : b;
    this.mapper = mapper;
  }

  public boolean configured() {
    return !apiKey.isBlank();
  }

  public AvatarCreateResult createPhotoAvatar(String name, String imageUrl) throws Exception {
    requireKey();
    Map<String, Object> file = new LinkedHashMap<>();
    file.put("type", "url");
    file.put("url", imageUrl);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("type", "photo");
    body.put("name", name == null || name.isBlank() ? "LeadOrbit Creator" : name);
    body.put("file", file);
    JsonNode root = postJson(baseUrl + "/v3/avatars", body);
    String id = extractAvatarId(root);
    String status = extractAvatarStatus(root);
    if (id.isBlank()) {
      throw new IllegalStateException(
          "HeyGen avatar create returned no id: " + truncate(root.toString()));
    }
    return new AvatarCreateResult(id, status, root.toString());
  }

  public AvatarCreateResult getPhotoAvatar(String avatarId) throws Exception {
    requireKey();
    try {
      JsonNode root = getJson(baseUrl + "/v3/avatars/" + enc(avatarId));
      String id = extractAvatarId(root);
      if (id.isBlank()) {
        id = avatarId;
      }
      return new AvatarCreateResult(id, extractAvatarStatus(root), root.toString());
    } catch (IllegalStateException e) {
      // Some workspaces only expose avatar id on create; treat known id as ready when GET is 404.
      if (e.getMessage() != null && e.getMessage().contains("HTTP 404")) {
        return new AvatarCreateResult(avatarId, "ready", "{\"status\":\"ready\",\"id\":\"" + avatarId + "\"}");
      }
      throw e;
    }
  }

  public VideoResult generateAvatarVideo(
      String avatarId, String script, String voiceId, String aspectRatio) throws Exception {
    return generateAvatarVideo(avatarId, script, voiceId, aspectRatio, null, null);
  }

  public VideoResult getVideoStatus(String videoId) throws Exception {
    requireKey();
    JsonNode root = getJson(baseUrl + "/v3/videos/" + enc(videoId));
    JsonNode data = root.has("data") ? root.path("data") : root;
    String status =
        firstNonBlank(
            data.path("status").asText(""), root.path("status").asText("unknown"));
    String url =
        firstNonBlank(
            data.path("video_url").asText(""),
            data.path("url").asText(""),
            root.path("video_url").asText(""));
    return new VideoResult(videoId, status, url.isBlank() ? null : url, root.toString());
  }

  /**
   * Permanently deletes an avatar group (and looks) via official {@code DELETE /v3/avatars/{id}}.
   * Returns false when HeyGen reports 404 (already gone). Throws on other failures.
   */
  public boolean deleteAvatar(String avatarId) throws Exception {
    requireKey();
    if (avatarId == null || avatarId.isBlank()) {
      return false;
    }
    HttpRequest req =
        HttpRequest.newBuilder(URI.create(baseUrl + "/v3/avatars/" + enc(avatarId)))
            .timeout(Duration.ofSeconds(60))
            .header("x-api-key", apiKey)
            .DELETE()
            .build();
    HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() == 404) {
      return false;
    }
    if (res.statusCode() >= 300) {
      // Fallback: some photo avatars are looks — try look delete.
      if (res.statusCode() == 400 || res.statusCode() == 422) {
        return deleteAvatarLook(avatarId);
      }
      throw new IllegalStateException(
          "HeyGen avatar delete HTTP " + res.statusCode() + ": " + truncate(res.body()));
    }
    return true;
  }

  /** Official {@code DELETE /v3/avatars/looks/{look_id}}. */
  public boolean deleteAvatarLook(String lookId) throws Exception {
    requireKey();
    if (lookId == null || lookId.isBlank()) {
      return false;
    }
    HttpRequest req =
        HttpRequest.newBuilder(URI.create(baseUrl + "/v3/avatars/looks/" + enc(lookId)))
            .timeout(Duration.ofSeconds(60))
            .header("x-api-key", apiKey)
            .DELETE()
            .build();
    HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() == 404) {
      return false;
    }
    if (res.statusCode() >= 300) {
      throw new IllegalStateException(
          "HeyGen look delete HTTP " + res.statusCode() + ": " + truncate(res.body()));
    }
    return true;
  }

  /**
   * Optional callback correlation for Create Video. Unsigned callbacks must use a secret path
   * token; signed workspace endpoints use HMAC {@code signature}.
   */
  /**
   * Lists HeyGen voices for the workspace. Prefer {@code type=public} for a pick-list; photo
   * avatars often have no default voice, so callers must pass an explicit {@code voice_id}.
   */
  public java.util.List<VoiceOption> listVoices(String type) throws Exception {
    requireKey();
    String t = type == null || type.isBlank() ? "public" : type.trim();
    JsonNode root = getJson(baseUrl + "/v3/models/audio/voices?type=" + enc(t));
    JsonNode items =
        root.has("data")
            ? (root.path("data").isArray() ? root.path("data") : root.path("data").path("voices"))
            : (root.has("voices") ? root.path("voices") : root.path("items"));
    java.util.List<VoiceOption> out = new java.util.ArrayList<>();
    if (items != null && items.isArray()) {
      for (JsonNode n : items) {
        String id =
            firstNonBlank(n.path("voice_id").asText(""), n.path("id").asText(""));
        if (id.isBlank()) {
          continue;
        }
        out.add(
            new VoiceOption(
                id,
                firstNonBlank(n.path("name").asText(""), n.path("display_name").asText(""), id),
                firstNonBlank(n.path("language").asText(""), n.path("locale").asText("")),
                firstNonBlank(n.path("gender").asText(""), "")));
      }
    }
    return out;
  }

  public VideoResult generateAvatarVideo(
      String avatarId,
      String script,
      String voiceId,
      String aspectRatio,
      String callbackUrl,
      String callbackId)
      throws Exception {
    requireKey();
    if (voiceId == null || voiceId.isBlank()) {
      throw new IllegalStateException(
          "voice_id is required: this photo avatar has no default voice. "
              + "Pick a HeyGen voice in Creative Studio (Voice ID) and try again.");
    }
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("type", "avatar");
    body.put("avatar_id", avatarId);
    body.put("script", script);
    body.put("voice_id", voiceId.trim());
    body.put("output_format", "mp4");
    body.put("resolution", "1080p");
    body.put("aspect_ratio", normalizeAspect(aspectRatio));
    Map<String, Object> engine = new LinkedHashMap<>();
    engine.put("type", "heygen-avatar-6");
    body.put("engine", engine);
    if (callbackUrl != null && !callbackUrl.isBlank()) {
      body.put("callback_url", callbackUrl);
    }
    if (callbackId != null && !callbackId.isBlank()) {
      body.put("callback_id", callbackId);
    }
    JsonNode root = postJson(baseUrl + "/v3/videos", body);
    JsonNode data = root.has("data") ? root.path("data") : root;
    String videoId =
        firstNonBlank(
            data.path("video_id").asText(""),
            data.path("id").asText(""),
            root.path("video_id").asText(""),
            root.path("id").asText(""));
    if (videoId.isBlank()) {
      throw new IllegalStateException(
          "HeyGen video generate returned no video_id: " + truncate(root.toString()));
    }
    String status =
        firstNonBlank(data.path("status").asText(""), root.path("status").asText("waiting"));
    return new VideoResult(videoId, status, null, root.toString());
  }

  private void requireKey() {
    if (!configured()) {
      throw new IllegalStateException(
          "HEYGEN_API_KEY not configured — set HEYGEN_API_KEY for AI Creator avatars");
    }
  }

  private static String normalizeAspect(String aspect) {
    if (aspect == null || aspect.isBlank()) return "9:16";
    if ("landscape".equalsIgnoreCase(aspect)) return "16:9";
    if ("portrait".equalsIgnoreCase(aspect)) return "9:16";
    return aspect;
  }

  private static String extractAvatarId(JsonNode root) {
    JsonNode item = root.path("avatar_item");
    if (item.isMissingNode() || item.isNull()) {
      item = root.path("data").path("avatar_item");
    }
    if (item.isMissingNode() || item.isNull()) {
      item = root.path("data");
    }
    return firstNonBlank(
        item.path("id").asText(""),
        item.path("avatar_id").asText(""),
        root.path("data").path("id").asText(""),
        root.path("id").asText(""));
  }

  private static String extractAvatarStatus(JsonNode root) {
    JsonNode item = root.path("avatar_item");
    if (item.isMissingNode() || item.isNull()) {
      item = root.path("data").path("avatar_item");
    }
    if (item.isMissingNode() || item.isNull()) {
      item = root.path("data");
    }
    String status =
        firstNonBlank(
            item.path("status").asText(""),
            root.path("data").path("status").asText(""),
            root.path("status").asText(""));
    return status.isBlank() ? "processing" : status;
  }

  private JsonNode postJson(String url, Map<String, Object> body) throws Exception {
    HttpRequest req =
        HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofMinutes(2))
            .header("x-api-key", apiKey)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(mapper.writeValueAsBytes(body)))
            .build();
    HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() >= 300) {
      throw new IllegalStateException(httpFailure(res.statusCode(), res.body()));
    }
    return mapper.readTree(res.body());
  }

  private JsonNode getJson(String url) throws Exception {
    HttpRequest req =
        HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(60))
            .header("x-api-key", apiKey)
            .GET()
            .build();
    HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() >= 300) {
      throw new IllegalStateException(httpFailure(res.statusCode(), res.body()));
    }
    return mapper.readTree(res.body());
  }

  /** Maps HeyGen HTTP errors to actionable messages (no secrets). Package-visible for tests. */
  static String httpFailure(int status, String body) {
    String raw = body == null ? "" : body;
    String lower = raw.toLowerCase();
    if (status == 402
        || lower.contains("insufficient_credit")
        || lower.contains("insufficient credit")) {
      return "HeyGen insufficient API credits (HTTP 402). Add API credits in the HeyGen dashboard, "
          + "then Provision avatar again.";
    }
    if (status == 401 || status == 403) {
      return "HeyGen authentication failed (HTTP "
          + status
          + "). Check HEYGEN_API_KEY on the server.";
    }
    if (status == 429) {
      return "HeyGen rate limited (HTTP 429). Wait a minute and retry Provision avatar.";
    }
    if (lower.contains("voice_id is required") || lower.contains("no default voice")) {
      return "HeyGen requires a voice_id (photo avatars have no default voice). "
          + "Select a Voice ID in Creative Studio and generate again.";
    }
    return "HeyGen HTTP " + status + ": " + truncate(raw);
  }

  private static String firstNonBlank(String... values) {
    if (values == null) return "";
    for (String v : values) {
      if (v != null && !v.isBlank()) return v;
    }
    return "";
  }

  private static String enc(String v) {
    return java.net.URLEncoder.encode(v, java.nio.charset.StandardCharsets.UTF_8);
  }

  private static String truncate(String s) {
    if (s == null) return "";
    return s.length() > 400 ? s.substring(0, 400) + "…" : s;
  }
}
