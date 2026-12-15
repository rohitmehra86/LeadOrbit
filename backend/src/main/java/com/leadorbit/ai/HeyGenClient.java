package com.leadorbit.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * HeyGen avatar + talking avatar video client. Requires {@code HEYGEN_API_KEY}.
 * Uses currently documented v2 endpoints; fails clearly when the key is absent.
 */
@Component
public class HeyGenClient {

  public record AvatarCreateResult(String avatarId, String status, String rawJson) {}

  public record VideoResult(String videoId, String status, String videoUrl, String rawJson) {}

  private final String apiKey;
  private final ObjectMapper mapper;
  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();

  public HeyGenClient(
      @Value("${leadorbit.heygen.api-key:}") String apiKey, ObjectMapper mapper) {
    this.apiKey = apiKey == null ? "" : apiKey.trim();
    this.mapper = mapper;
  }

  public boolean configured() {
    return !apiKey.isBlank();
  }

  public AvatarCreateResult createPhotoAvatar(String name, String imageUrl) throws Exception {
    requireKey();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("name", name);
    body.put("image_url", imageUrl);
    JsonNode root = postJson("https://api.heygen.com/v2/photo_avatar", body);
    JsonNode data = root.path("data");
    String id = data.path("id").asText(data.path("avatar_id").asText(""));
    String status = data.path("status").asText("processing");
    if (id.isBlank()) {
      throw new IllegalStateException("HeyGen avatar create returned no id: " + truncate(root.toString()));
    }
    return new AvatarCreateResult(id, status, root.toString());
  }

  public AvatarCreateResult getPhotoAvatar(String avatarId) throws Exception {
    requireKey();
    JsonNode root = getJson("https://api.heygen.com/v2/photo_avatar/" + enc(avatarId));
    JsonNode data = root.path("data");
    return new AvatarCreateResult(
        data.path("id").asText(avatarId),
        data.path("status").asText("unknown"),
        root.toString());
  }

  public VideoResult generateAvatarVideo(
      String avatarId, String script, String voiceId, String aspectRatio) throws Exception {
    requireKey();
    Map<String, Object> character = new LinkedHashMap<>();
    character.put("type", "avatar");
    character.put("avatar_id", avatarId);
    character.put("avatar_style", "normal");

    Map<String, Object> voice = new LinkedHashMap<>();
    voice.put("type", "text");
    voice.put("input_text", script);
    if (voiceId != null && !voiceId.isBlank()) {
      voice.put("voice_id", voiceId);
    }

    Map<String, Object> videoInput = new LinkedHashMap<>();
    videoInput.put("character", character);
    videoInput.put("voice", voice);

    Map<String, Object> body = new LinkedHashMap<>();
    body.put("video_inputs", List.of(videoInput));
    body.put("dimension", dimension(aspectRatio));
    JsonNode root = postJson("https://api.heygen.com/v2/video/generate", body);
    JsonNode data = root.path("data");
    String videoId = data.path("video_id").asText("");
    if (videoId.isBlank()) {
      throw new IllegalStateException("HeyGen video generate returned no video_id");
    }
    return new VideoResult(videoId, "processing", null, root.toString());
  }

  public VideoResult getVideoStatus(String videoId) throws Exception {
    requireKey();
    JsonNode root =
        getJson("https://api.heygen.com/v1/video_status.get?video_id=" + enc(videoId));
    JsonNode data = root.path("data");
    return new VideoResult(
        videoId,
        data.path("status").asText("unknown"),
        data.path("video_url").asText(null),
        root.toString());
  }

  private void requireKey() {
    if (!configured()) {
      throw new IllegalStateException(
          "HEYGEN_API_KEY not configured — set HEYGEN_API_KEY for AI Creator avatars");
    }
  }

  private Map<String, Object> dimension(String aspect) {
    if ("16:9".equals(aspect) || "landscape".equals(aspect)) {
      return Map.of("width", 1280, "height", 720);
    }
    return Map.of("width", 720, "height", 1280);
  }

  private JsonNode postJson(String url, Map<String, Object> body) throws Exception {
    HttpRequest req =
        HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofMinutes(2))
            .header("X-Api-Key", apiKey)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(mapper.writeValueAsBytes(body)))
            .build();
    HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() >= 300) {
      throw new IllegalStateException(
          "HeyGen HTTP " + res.statusCode() + ": " + truncate(res.body()));
    }
    return mapper.readTree(res.body());
  }

  private JsonNode getJson(String url) throws Exception {
    HttpRequest req =
        HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(60))
            .header("X-Api-Key", apiKey)
            .GET()
            .build();
    HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() >= 300) {
      throw new IllegalStateException(
          "HeyGen HTTP " + res.statusCode() + ": " + truncate(res.body()));
    }
    return mapper.readTree(res.body());
  }

  private static String enc(String v) {
    return java.net.URLEncoder.encode(v, java.nio.charset.StandardCharsets.UTF_8);
  }

  private static String truncate(String s) {
    if (s == null) return "";
    return s.length() > 400 ? s.substring(0, 400) + "…" : s;
  }
}
