package com.leadorbit.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CreativeApiController {

  private final OrgAccessService access;
  private final UserStore users;
  private final ObjectMapper mapper;
  private final String openaiKey;
  private final String openaiModel;

  public CreativeApiController(
      OrgAccessService access,
      UserStore users,
      ObjectMapper mapper,
      @Value("${leadorbit.openai.api-key:}") String openaiKey,
      @Value("${leadorbit.openai.model:gpt-4o-mini}") String openaiModel) {
    this.access = access;
    this.users = users;
    this.mapper = mapper;
    this.openaiKey = openaiKey == null ? "" : openaiKey.trim();
    this.openaiModel = openaiModel;
  }

  @PostMapping("/api/v1/orgs/{orgId}/creatives/generate")
  public Map<String, Object> generate(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) throws Exception {
    String userId = access.requireMembership(orgId);
    String propertyName = str(body.get("propertyName"), "Property");
    String location = str(body.get("location"), "your city");
    String tone = str(body.get("tone"), "professional");
    String placement = str(body.get("placement"), "facebook_feed");
    int variations = Math.min(5, Math.max(1, intVal(body.get("variations"), 3)));

    List<Map<String, Object>> items = new ArrayList<>();
    if (!openaiKey.isBlank()) {
      items.addAll(generateWithOpenAi(propertyName, location, tone, placement, variations));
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
    }
    users.audit(orgId, userId, "creative.generate", propertyName + " x" + items.size());
    return Map.of(
        "items",
        items,
        "openaiConfigured",
        !openaiKey.isBlank(),
        "note",
        openaiKey.isBlank()
            ? "OPENAI_API_KEY not set — returned Meta-safe template variations"
            : "Generated with OpenAI");
  }

  private List<Map<String, Object>> generateWithOpenAi(
      String propertyName, String location, String tone, String placement, int variations)
      throws Exception {
    String prompt =
        """
        Generate %d Facebook/Instagram real-estate lead-ad copy variations for "%s" in %s.
        Tone: %s. Placement: %s.
        Respect Meta housing advertising policies: no discriminatory targeting language.
        Return strict JSON: {"items":[{"primaryText":"...","headline":"...","description":"...","callToAction":"LEARN_MORE|SIGN_UP|GET_QUOTE"}]}
        """
            .formatted(variations, propertyName, location, tone, placement);

    String payload =
        mapper.writeValueAsString(
            Map.of(
                "model",
                openaiModel,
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

    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(URI.create("https://api.openai.com/v1/chat/completions"))
            .timeout(Duration.ofSeconds(45))
            .header("Authorization", "Bearer " + openaiKey)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(payload))
            .build();
    HttpResponse<String> response =
        HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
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
      item.put("source", "openai");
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
