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
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Budget creative gateway for Flux images and Kling/Luma-class video via fal.ai.
 * Requires {@code FAL_KEY}. Never fabricates media URLs.
 */
@Component
public class FalAiClient {

  public record FalImage(byte[] bytes, String contentType, String model) {}

  public record FalVideo(String url, String model, int durationSec, double estimatedCostUsd) {}

  private final String apiKey;
  private final ObjectMapper mapper;
  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();

  public FalAiClient(
      @Value("${leadorbit.fal.api-key:}") String apiKey, ObjectMapper mapper) {
    this.apiKey = apiKey == null ? "" : apiKey.trim();
    this.mapper = mapper;
  }

  public boolean configured() {
    return !apiKey.isBlank();
  }

  public Optional<FalImage> generateFluxImage(String prompt, String aspectRatio) throws Exception {
    requireKey();
    String model = "fal-ai/flux/schnell";
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("prompt", prompt);
    body.put("image_size", mapAspect(aspectRatio));
    body.put("num_images", 1);
    JsonNode root = postJson("https://fal.run/" + model, body);
    String url = root.path("images").path(0).path("url").asText("");
    if (url.isBlank()) {
      throw new IllegalStateException("fal Flux returned no image URL");
    }
    byte[] bytes = download(url);
    return Optional.of(new FalImage(bytes, "image/png", model));
  }

  public FalVideo generateKlingVideo(String prompt, int durationSec, String aspectRatio)
      throws Exception {
    requireKey();
    int dur = Math.min(20, Math.max(5, durationSec));
    String model = "fal-ai/kling-video/v1/standard/text-to-video";
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("prompt", prompt);
    body.put("duration", String.valueOf(dur));
    body.put("aspect_ratio", aspectRatio == null || aspectRatio.isBlank() ? "9:16" : aspectRatio);
    JsonNode root = postJson("https://fal.run/" + model, body);
    String url = root.path("video").path("url").asText("");
    if (url.isBlank()) {
      url = root.path("video_url").asText("");
    }
    if (url.isBlank()) {
      throw new IllegalStateException("fal Kling returned no video URL");
    }
    double cost = dur * 0.04;
    return new FalVideo(url, model, dur, cost);
  }

  private void requireKey() {
    if (!configured()) {
      throw new IllegalStateException(
          "FAL_KEY not configured — set FAL_KEY on the server for Flux/Kling creatives");
    }
  }

  private JsonNode postJson(String url, Map<String, Object> body) throws Exception {
    byte[] payload = mapper.writeValueAsBytes(body);
    HttpRequest req =
        HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofMinutes(6))
            .header("Authorization", "Key " + apiKey)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofByteArray(payload))
            .build();
    HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
    if (res.statusCode() >= 300) {
      throw new IllegalStateException(
          "fal.ai HTTP " + res.statusCode() + ": " + truncate(res.body()));
    }
    return mapper.readTree(res.body());
  }

  private byte[] download(String url) throws Exception {
    HttpRequest req =
        HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(2)).GET().build();
    HttpResponse<byte[]> res = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
    if (res.statusCode() >= 300) {
      throw new IllegalStateException("fal media download HTTP " + res.statusCode());
    }
    return res.body();
  }

  private static String mapAspect(String aspect) {
    if (aspect == null) return "square_hd";
    return switch (aspect.trim()) {
      case "9:16", "story", "reels" -> "portrait_16_9";
      case "16:9", "landscape" -> "landscape_16_9";
      case "4:5" -> "portrait_4_3";
      default -> "square_hd";
    };
  }

  private static String truncate(String s) {
    if (s == null) return "";
    return s.length() > 400 ? s.substring(0, 400) + "…" : s;
  }
}
