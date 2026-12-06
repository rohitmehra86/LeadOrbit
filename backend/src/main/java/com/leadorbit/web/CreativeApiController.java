package com.leadorbit.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.ai.AiConfigResolver;
import com.leadorbit.meta.CreativeTemplates;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.UserStore;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class CreativeApiController {

  private final OrgAccessService access;
  private final UserStore users;
  private final ObjectMapper mapper;
  private final AiConfigResolver aiConfig;
  private final String openaiKey;
  private final String openaiModel;

  public CreativeApiController(
      OrgAccessService access,
      UserStore users,
      ObjectMapper mapper,
      AiConfigResolver aiConfig,
      @Value("${leadorbit.openai.api-key:}") String openaiKey,
      @Value("${leadorbit.openai.model:gpt-4o-mini}") String openaiModel) {
    this.access = access;
    this.users = users;
    this.mapper = mapper;
    this.aiConfig = aiConfig;
    this.openaiKey = openaiKey == null ? "" : openaiKey.trim();
    this.openaiModel = openaiModel;
  }

  @PostMapping("/api/v1/orgs/{orgId}/creatives/generate")
  public Map<String, Object> generate(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) throws Exception {
    String userId = access.requireMembership(orgId);
    boolean requireAi = Boolean.TRUE.equals(body.get("requireAi"));
    Optional<AiConfigResolver.ResolvedAi> resolved =
        aiConfig.resolve(orgId, userId, str(body.get("provider"), "openai"));
    // Platform OpenAI is not a silent fallback — only AiConfigResolver managed entitlement resolves it.
    if (resolved.isEmpty() && requireAi) {
      throw new ResponseStatusException(HttpStatus.FAILED_DEPENDENCY, "AI_CONFIGURATION_REQUIRED");
    }

    String propertyName = str(body.get("propertyName"), "Property");
    String location = str(body.get("location"), "your city");
    String tone = str(body.get("tone"), "professional");
    String placement = str(body.get("placement"), "facebook_feed");
    int variations = Math.min(5, Math.max(1, intVal(body.get("variations"), 3)));

    List<Map<String, Object>> items = new ArrayList<>();
    String sourceNote = "template";
    if (resolved.isPresent()) {
      AiConfigResolver.ResolvedAi cfg = resolved.get();
      String key = "__platform__".equals(cfg.apiKey()) ? openaiKey : cfg.apiKey();
      String endpoint =
          "openrouter".equals(cfg.provider())
              ? "https://openrouter.ai/api/v1/chat/completions"
              : "https://api.openai.com/v1/chat/completions";
      if (!key.isBlank()
          && ("openai".equals(cfg.provider()) || "openrouter".equals(cfg.provider()))) {
        items.addAll(
            generateWithChatApi(
                key, endpoint, cfg.provider(), propertyName, location, tone, placement, variations));
        sourceNote = cfg.source() + ":" + cfg.provider();
      }
    }
    if (items.isEmpty()) {
      // Deterministic template variations — not fabricated performance metrics.
      String[] keys = {"urgency", "local_proof", "benefit_first", "ugc_voice", "checklist"};
      for (int i = 0; i < variations; i++) {
        String key = keys[i % keys.length];
        Map<String, String> applied = CreativeTemplates.apply(key, propertyName, location);
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", key + "-" + (i + 1));
        item.put("templateKey", key);
        item.put("primaryText", applied.get("primaryText"));
        item.put("headline", applied.get("headline"));
        item.put("description", applied.get("description"));
        item.put("callToAction", applied.get("callToAction"));
        item.put("placement", placement);
        item.put("source", "template");
        items.add(item);
      }
      sourceNote = "template";
    }
    users.audit(orgId, userId, "creative.generate", propertyName + " x" + items.size());
    boolean configured = resolved.isPresent();
    return Map.of(
        "items",
        items,
        "openaiConfigured",
        configured,
        "aiConfigured",
        configured,
        "note",
        configured
            ? "Generated via " + sourceNote
            : "AI_CONFIGURATION_REQUIRED — returned Meta-safe template variations");
  }

  private List<Map<String, Object>> generateWithChatApi(
      String apiKey,
      String endpoint,
      String provider,
      String propertyName,
      String location,
      String tone,
      String placement,
      int variations)
      throws Exception {
    String prompt =
        """
        Generate %d Facebook/Instagram real-estate lead-ad copy variations for "%s" in %s.
        Tone: %s. Placement: %s.
        Respect Meta housing advertising policies: no discriminatory targeting language.
        Return strict JSON: {"items":[{"primaryText":"...","headline":"...","description":"...","callToAction":"LEARN_MORE|SIGN_UP|GET_QUOTE"}]}
        """
            .formatted(variations, propertyName, location, tone, placement);

    String model = "openrouter".equals(provider) ? "openai/gpt-4o-mini" : openaiModel;
    String payload =
        mapper.writeValueAsString(
            Map.of(
                "model",
                model,
                "temperature",
                0.7,
                "response_format",
                Map.of("type", "json_object"),
                "messages",
                List.of(
                    Map.of(
                        "role",
                        "system",
                        "content",
                        "You write compliant Meta real-estate ad copy. Output JSON only."),
                    Map.of("role", "user", "content", prompt))));

    HttpRequest.Builder builder =
        HttpRequest.newBuilder()
            .uri(URI.create(endpoint))
            .timeout(Duration.ofSeconds(45))
            .header("Authorization", "Bearer " + apiKey)
            .header("Content-Type", "application/json");
    if ("openrouter".equals(provider)) {
      builder.header("HTTP-Referer", "https://leadorbit.app").header("X-Title", "LeadOrbit");
    }
    HttpResponse<String> response =
        HttpClient.newHttpClient()
            .send(builder.POST(HttpRequest.BodyPublishers.ofString(payload)).build(), HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() >= 300) {
      return List.of();
    }
    JsonNode root = mapper.readTree(response.body());
    String content = root.path("choices").path(0).path("message").path("content").asText("");
    if (content.isBlank()) {
      return List.of();
    }
    JsonNode parsed = mapper.readTree(content);
    List<Map<String, Object>> items = new ArrayList<>();
    int i = 1;
    for (JsonNode n : parsed.path("items")) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("id", "ai-" + i++);
      item.put("primaryText", n.path("primaryText").asText());
      item.put("headline", n.path("headline").asText());
      item.put("description", n.path("description").asText());
      item.put("callToAction", n.path("callToAction").asText("LEARN_MORE"));
      item.put("placement", placement);
      item.put("source", provider);
      items.add(item);
    }
    return items;
  }

  private static String str(Object v, String fallback) {
    if (v == null) {
      return fallback;
    }
    String s = String.valueOf(v).trim();
    return s.isBlank() ? fallback : s;
  }

  private static int intVal(Object v, int fallback) {
    if (v instanceof Number n) {
      return n.intValue();
    }
    try {
      return Integer.parseInt(String.valueOf(v));
    } catch (Exception e) {
      return fallback;
    }
  }
}
