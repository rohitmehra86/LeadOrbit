package com.leadorbit.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Durable mid-flight state for {@code video_generate} / compose hand-off. Stored in {@code
 * result_json} so restart recovery can skip Gemini when raw bytes already exist.
 */
public final class VideoJobCheckpoint {

  public static final String RAW_FOLDER = "ai-videos-raw";
  public static final String FINAL_FOLDER = "ai-videos";

  private VideoJobCheckpoint() {}

  public static String rawObjectName(String jobId) {
    return "gemini-raw-" + jobId + ".mp4";
  }

  public static String finalObjectName(String jobId) {
    return "gemini-" + jobId + ".mp4";
  }

  public static Map<String, Object> baseFrom(JsonNode existing) {
    Map<String, Object> m = new LinkedHashMap<>();
    if (existing == null || !existing.isObject()) {
      return m;
    }
    existing
        .fields()
        .forEachRemaining(
            e -> {
              JsonNode v = e.getValue();
              if (v == null || v.isNull()) {
                return;
              }
              if (v.isTextual()) {
                m.put(e.getKey(), v.asText());
              } else if (v.isNumber()) {
                m.put(e.getKey(), v.numberValue());
              } else if (v.isBoolean()) {
                m.put(e.getKey(), v.asBoolean());
              } else {
                m.put(e.getKey(), v.toString());
              }
            });
    return m;
  }

  public static String phaseOf(JsonNode result) {
    if (result == null || result.isNull()) {
      return VideoPipelinePhase.QUEUED.wire();
    }
    String phase = result.path("phase").asText("");
    if (!phase.isBlank()) {
      return phase;
    }
    if (hasText(result, "rawStoragePath")) {
      return VideoPipelinePhase.COMPOSING.wire();
    }
    return VideoPipelinePhase.QUEUED.wire();
  }

  public static boolean hasRawVideo(JsonNode result) {
    return hasText(result, "rawStoragePath");
  }

  public static boolean hasFinalVideo(JsonNode result) {
    return hasText(result, "storagePath") || hasText(result, "finalStoragePath");
  }

  public static String rawStoragePath(JsonNode result) {
    return text(result, "rawStoragePath");
  }

  public static String finalStoragePath(JsonNode result) {
    String p = text(result, "finalStoragePath");
    if (!p.isBlank()) {
      return p;
    }
    return text(result, "storagePath");
  }

  public static Map<String, Object> withPhase(
      Map<String, Object> checkpoint, VideoPipelinePhase phase, Instant heartbeatAt) {
    Map<String, Object> next = new LinkedHashMap<>(checkpoint);
    next.put("phase", phase.wire());
    if (heartbeatAt != null) {
      next.put("heartbeatAt", heartbeatAt.toString());
    }
    next.put("pipeline", "video-compose-worker");
    return next;
  }

  public static Map<String, Object> withError(
      Map<String, Object> checkpoint, StudioJobErrorKind kind, String message) {
    Map<String, Object> next = new LinkedHashMap<>(checkpoint);
    next.put("phase", VideoPipelinePhase.FAILED.wire());
    next.put("errorKind", kind.wire());
    if (message != null && !message.isBlank()) {
      next.put("errorMessage", message);
    }
    return next;
  }

  public static ObjectNode asObject(ObjectMapper mapper, String resultJson) {
    try {
      JsonNode n = mapper.readTree(resultJson == null || resultJson.isBlank() ? "{}" : resultJson);
      if (n instanceof ObjectNode on) {
        return on;
      }
    } catch (Exception ignored) {
    }
    return mapper.createObjectNode();
  }

  private static boolean hasText(JsonNode n, String field) {
    return !text(n, field).isBlank();
  }

  private static String text(JsonNode n, String field) {
    if (n == null) {
      return "";
    }
    String v = n.path(field).asText("");
    return v == null ? "" : v.trim();
  }
}
