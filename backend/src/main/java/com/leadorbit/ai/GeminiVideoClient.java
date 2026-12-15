package com.leadorbit.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Production Gemini API video generation for Creative Studio.
 *
 * <p>As of late 2026, Veo 3.1 Preview models ({@code veo-3.1-*-generate-preview}) were shut down on
 * the Gemini API. The supported Gemini API path with {@code GEMINI_API_KEY} is Gemini Omni Flash
 * ({@code gemini-omni-1.2-flash}) via the Interactions API (async {@code background: true}). GA Veo
 * on Vertex/Enterprise is out of scope for this API-key integration.
 *
 * <p>Never fabricates video URLs when the key is missing.
 */
@Component
public class GeminiVideoClient {

  public record GeminiVideo(
      byte[] bytes, String contentType, String model, String interactionId, int durationSec) {}

  private final String apiKey;
  private final String model;
  private final ObjectMapper mapper;
  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();

  public GeminiVideoClient(
      @Value("${leadorbit.gemini.api-key:}") String apiKey,
      @Value("${leadorbit.gemini.video-model:gemini-omni-1.2-flash}") String model,
      ObjectMapper mapper) {
    this.apiKey = apiKey == null ? "" : apiKey.trim();
    this.model =
        model == null || model.isBlank() ? "gemini-omni-1.2-flash" : model.trim();
    this.mapper = mapper;
  }

  public boolean configured() {
    return !apiKey.isBlank();
  }

  public String model() {
    return model;
  }

  /**
   * Text-to-video or image-to-video. Polls the Interactions API until completed or failed.
   *
   * @param referenceImageUrl optional property/photo URL for image-to-video
   * @param onProgress optional 0–100 progress callback while polling
   */
  public GeminiVideo generateVideo(
      String prompt,
      int durationSec,
      String aspectRatio,
      String referenceImageUrl,
      IntConsumer onProgress)
      throws Exception {
    requireKey();
    if (prompt == null || prompt.isBlank()) {
      throw new IllegalArgumentException("prompt is required for Gemini video generation");
    }
    int dur = clampDuration(durationSec);
    String aspect = normalizeAspect(aspectRatio);

    Map<String, Object> body = new LinkedHashMap<>();
    body.put("model", model);
    body.put("background", true);
    body.put("store", true);

    List<Map<String, Object>> input = new ArrayList<>();
    boolean imageToVideo = referenceImageUrl != null && !referenceImageUrl.isBlank();
    if (imageToVideo) {
      ImageRef image = fetchImageAsBase64(referenceImageUrl);
      Map<String, Object> imagePart = new LinkedHashMap<>();
      imagePart.put("type", "image");
      imagePart.put("data", image.base64());
      imagePart.put("mime_type", image.mimeType());
      input.add(imagePart);
      input.add(
          Map.of(
              "type",
              "text",
              "text",
              prompt
                  + " Animate from the provided property photograph as the starting frame."
                  + " Preserve the real building identity; do not replace it with a fabricated property."));
      body.put(
          "generation_config",
          Map.of("video_config", Map.of("task", "image_to_video")));
    } else {
      input.add(Map.of("type", "text", "text", prompt));
    }
    body.put("input", input);

    Map<String, Object> responseFormat = new LinkedHashMap<>();
    responseFormat.put("type", "video");
    responseFormat.put("aspect_ratio", aspect);
    responseFormat.put("duration", dur + "s");
    body.put("response_format", responseFormat);

    if (onProgress != null) onProgress.accept(15);
    JsonNode started = postJson("https://generativelanguage.googleapis.com/v1beta/interactions", body);
    String interactionId = started.path("id").asText("");
    if (interactionId.isBlank()) {
      throw new IllegalStateException(
          "Gemini video create returned no interaction id: " + truncate(started.toString()));
    }

    JsonNode latest = started;
    String status = started.path("status").asText("in_progress");
    for (int i = 0; i < 90; i++) {
      if ("completed".equalsIgnoreCase(status)) {
        break;
      }
      if ("failed".equalsIgnoreCase(status) || "cancelled".equalsIgnoreCase(status)) {
        throw new IllegalStateException(
            "Gemini video "
                + status
                + ": "
                + truncate(latest.path("error").asText(latest.toString())));
      }
      if (onProgress != null) {
        onProgress.accept(Math.min(90, 20 + i));
      }
      Thread.sleep(5000);
      latest = getJson("https://generativelanguage.googleapis.com/v1beta/interactions/" + enc(interactionId));
      status = latest.path("status").asText("in_progress");
    }
    if (!"completed".equalsIgnoreCase(status)) {
      throw new IllegalStateException(
          "Gemini video still processing after timeout (interactionId=" + interactionId + ")");
    }

    byte[] bytes = extractVideoBytes(latest);
    if (bytes.length == 0) {
      throw new IllegalStateException(
          "Gemini interaction completed without video bytes (interactionId=" + interactionId + ")");
    }
    if (onProgress != null) onProgress.accept(95);
    return new GeminiVideo(bytes, "video/mp4", model, interactionId, dur);
  }

  private record ImageRef(String base64, String mimeType) {}

  private ImageRef fetchImageAsBase64(String url) throws Exception {
    HttpRequest req =
        HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(2)).GET().build();
    HttpResponse<byte[]> res = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
    if (res.statusCode() >= 300 || res.body() == null || res.body().length == 0) {
      throw new IllegalStateException(
          "Could not download reference image for image-to-video (HTTP " + res.statusCode() + ")");
    }
    String mime =
        res.headers()
            .firstValue("content-type")
            .orElse("image/jpeg")
            .split(";")[0]
            .trim()
            .toLowerCase();
    if (!mime.startsWith("image/")) {
      mime = "image/jpeg";
    }
    return new ImageRef(Base64.getEncoder().encodeToString(res.body()), mime);
  }

  private byte[] extractVideoBytes(JsonNode root) {
    // Prefer convenience field if present (some gateways mirror SDK shape).
    String direct = root.path("output_video").path("data").asText("");
    if (!direct.isBlank()) {
      return Base64.getDecoder().decode(direct);
    }
    JsonNode steps = root.path("steps");
    if (steps.isArray()) {
      for (JsonNode step : steps) {
        JsonNode content = step.path("content");
        if (!content.isArray()) continue;
        for (JsonNode part : content) {
          if ("video".equals(part.path("type").asText())) {
            String data = part.path("data").asText("");
            if (!data.isBlank()) {
              return Base64.getDecoder().decode(data);
            }
            String uri = part.path("uri").asText(part.path("url").asText(""));
            if (!uri.isBlank()) {
              try {
                return download(uri);
              } catch (Exception e) {
                throw new IllegalStateException("Failed to download Gemini video URI: " + e.getMessage());
              }
            }
          }
        }
      }
    }
    return new byte[0];
  }

  private byte[] download(String url) throws Exception {
    HttpRequest req =
        HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(5)).GET().build();
    HttpResponse<byte[]> res = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
    if (res.statusCode() >= 300) {
      throw new IllegalStateException("Gemini video download HTTP " + res.statusCode());
    }
    return res.body() == null ? new byte[0] : res.body();
  }

  private void requireKey() {
    if (!configured()) {
      throw new IllegalStateException(
          "GEMINI_API_KEY not configured — set GEMINI_API_KEY on the server for Creative Studio video");
    }
  }

  private JsonNode postJson(String url, Map<String, Object> body) throws Exception {
    HttpRequest req =
        HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofMinutes(2))
            .header("x-goog-api-key", apiKey)
            .header("Content-Type", "application/json")
            .header("Api-Revision", "2026-05-20")
            .POST(HttpRequest.BodyPublishers.ofByteArray(mapper.writeValueAsBytes(body)))
            .build();
    HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() >= 300) {
      throw new IllegalStateException(
          "Gemini Interactions HTTP " + res.statusCode() + ": " + truncate(res.body()));
    }
    return mapper.readTree(res.body());
  }

  private JsonNode getJson(String url) throws Exception {
    HttpRequest req =
        HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(60))
            .header("x-goog-api-key", apiKey)
            .header("Api-Revision", "2026-05-20")
            .GET()
            .build();
    HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() >= 300) {
      throw new IllegalStateException(
          "Gemini Interactions GET HTTP " + res.statusCode() + ": " + truncate(res.body()));
    }
    return mapper.readTree(res.body());
  }

  public static int clampDuration(int durationSec) {
    // Omni Flash supports whole seconds 3–15; Creative Studio shorts target 8–15.
    if (durationSec <= 0) return 8;
    return Math.min(15, Math.max(4, durationSec));
  }

  private static String normalizeAspect(String aspect) {
    if (aspect == null || aspect.isBlank()) return "9:16";
    String a = aspect.trim();
    if ("1:1".equals(a) || "square".equalsIgnoreCase(a)) {
      // Omni documents 9:16 and 16:9; map square to portrait for Reels-first inventory.
      return "9:16";
    }
    if ("16:9".equals(a) || "landscape".equalsIgnoreCase(a)) return "16:9";
    return "9:16";
  }

  private static String enc(String v) {
    return java.net.URLEncoder.encode(v, java.nio.charset.StandardCharsets.UTF_8);
  }

  private static String truncate(String s) {
    if (s == null) return "";
    return s.length() > 500 ? s.substring(0, 500) + "…" : s;
  }
}
