package com.leadorbit.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.store.AiCredentialStore;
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
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Multi-provider AI gateway. Uses BYOK keys from {@link AiConfigResolver}. Validates model
 * capabilities from the registry — never silently substitutes an incompatible model.
 */
@Service
public class ProviderAiGateway {

  public record ChatOutcome(String content, int promptTokens, int completionTokens, String model, String provider) {}

  public record ImageOutcome(String url, String revisedPrompt, String model, String provider, byte[] bytes, String contentType) {}

  private final ObjectMapper mapper;
  private final AiConfigResolver resolver;
  private final AiCredentialStore credentials;
  private final String platformOpenAiKey;
  private final String defaultChatModel;
  private final String defaultImageModel;
  private final String openAiApiBase;

  public ProviderAiGateway(
      ObjectMapper mapper,
      AiConfigResolver resolver,
      AiCredentialStore credentials,
      @Value("${leadorbit.openai.api-key:}") String platformOpenAiKey,
      @Value("${leadorbit.openai.model:gpt-4o-mini}") String defaultChatModel,
      @Value("${leadorbit.openai.image-model:gpt-image-2.5-sunburst}") String defaultImageModel,
      @Value("${leadorbit.openai.api-base:https://api.openai.com}") String openAiApiBase) {
    this.mapper = mapper;
    this.resolver = resolver;
    this.credentials = credentials;
    this.platformOpenAiKey = platformOpenAiKey == null ? "" : platformOpenAiKey.trim();
    this.defaultChatModel = defaultChatModel;
    this.defaultImageModel = defaultImageModel;
    String base =
        openAiApiBase == null || openAiApiBase.isBlank()
            ? "https://api.openai.com"
            : openAiApiBase.trim();
    this.openAiApiBase = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
  }

  public Optional<AiConfigResolver.ResolvedAi> requireConfig(String orgId, String userId, String provider) {
    Optional<AiConfigResolver.ResolvedAi> resolved = resolver.resolve(orgId, userId, provider);
    if (resolved.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.FAILED_DEPENDENCY, "AI_CONFIGURATION_REQUIRED");
    }
    return resolved;
  }

  public ChatOutcome chatJson(
      String orgId,
      String userId,
      String preferredProvider,
      String modelOverride,
      String system,
      String userPrompt)
      throws Exception {
    AiConfigResolver.ResolvedAi cfg = requireConfig(orgId, userId, preferredProvider).orElseThrow();
    String model =
        modelOverride != null && !modelOverride.isBlank()
            ? modelOverride
            : defaultModelFor(cfg, false);
    if (!credentials.supportsCapability(cfg.provider(), model, "text_generation")
        && !"managed".equals(cfg.source())
        && credentials.findCapability(cfg.provider(), model).isPresent()) {
      // Only fail when we know the model and it lacks text
      throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "AI_MODEL_CAPABILITY_UNSUPPORTED");
    }
    // If capability row missing for custom model, allow text attempt for openai/openrouter/anthropic
    String apiKey = resolveKey(cfg);
    return switch (cfg.provider()) {
      case "anthropic" -> chatAnthropic(apiKey, model, system, userPrompt, cfg.provider());
      case "google" -> chatGemini(apiKey, model, system, userPrompt, cfg.provider());
      case "openrouter" -> chatOpenAiCompatible(
          apiKey, "https://openrouter.ai/api/v1/chat/completions", model, system, userPrompt, true, cfg.provider());
      default -> chatOpenAiCompatible(
          apiKey, "https://api.openai.com/v1/chat/completions", model, system, userPrompt, false, cfg.provider());
    };
  }

  public ImageOutcome generateImage(
      String orgId, String userId, String preferredProvider, String modelOverride, String prompt, String size)
      throws Exception {
    AiConfigResolver.ResolvedAi cfg = requireConfig(orgId, userId, preferredProvider).orElseThrow();
    // Prefer direct OpenAI for images even if OpenRouter was preferred — OpenRouter may lack image models
    AiConfigResolver.ResolvedAi imageCfg = cfg;
    String model =
        modelOverride != null && !modelOverride.isBlank() ? modelOverride : defaultImageModel;

    // No silent provider fallback — caller must select an image-capable provider/model.
    if (credentials.findCapability(imageCfg.provider(), model).isPresent()
        && !credentials.supportsCapability(imageCfg.provider(), model, "image_generation")) {
      throw new ResponseStatusException(
          HttpStatus.UNPROCESSABLE_ENTITY,
          "AI_MODEL_CAPABILITY_UNSUPPORTED: selected provider/model cannot generate images");
    }
    if ("openrouter".equals(cfg.provider())
        && !credentials.supportsCapability("openrouter", model, "image_generation")) {
      throw new ResponseStatusException(
          HttpStatus.UNPROCESSABLE_ENTITY,
          "AI_MODEL_CAPABILITY_UNSUPPORTED: configure OpenAI (or an image-capable OpenRouter model) explicitly — no silent fallback");
    }

    if (!"openai".equals(imageCfg.provider()) && !"openrouter".equals(imageCfg.provider()) && !"managed".equals(imageCfg.source())) {
      throw new ResponseStatusException(
          HttpStatus.UNPROCESSABLE_ENTITY,
          "AI_MODEL_CAPABILITY_UNSUPPORTED: image generation requires OpenAI (or a verified image-capable OpenRouter model)");
    }

    String apiKey = resolveKey(imageCfg);
    String endpoint =
        "openrouter".equals(imageCfg.provider())
            ? "https://openrouter.ai/api/v1/images/generations"
            : openAiApiBase + "/v1/images/generations";
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("model", model);
    body.put("prompt", prompt);
    body.put("size", normalizeGptImageSize(size));
    body.put("n", 1);
    // GPT image models (gpt-image-*) reject response_format with HTTP 400
    // ("Unknown parameter: 'response_format'"). They always return b64_json.
    // Do not send response_format for OpenAI/OpenRouter GPT image requests.

    HttpRequest.Builder builder =
        HttpRequest.newBuilder()
            .uri(URI.create(endpoint))
            .timeout(Duration.ofSeconds(120))
            .header("Authorization", "Bearer " + apiKey)
            .header("Content-Type", "application/json");
    if ("openrouter".equals(imageCfg.provider())) {
      builder.header("HTTP-Referer", "https://leadorbit.app").header("X-Title", "LeadOrbit");
    }
    HttpResponse<String> response =
        HttpClient.newHttpClient()
            .send(
                builder.POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body))).build(),
                HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() >= 300) {
      throw new ResponseStatusException(
          HttpStatus.BAD_GATEWAY, imageProviderError("Image provider error", response.statusCode(), response.body()));
    }
    JsonNode data = mapper.readTree(response.body()).path("data");
    if (!data.isArray() || data.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Image provider returned no data");
    }
    JsonNode first = data.get(0);
    String url = first.path("url").asText("");
    String b64 = first.path("b64_json").asText("");
    byte[] bytes = null;
    String ct = "image/png";
    if (!url.isBlank()) {
      bytes = downloadBytes(url);
    } else if (!b64.isBlank()) {
      bytes = java.util.Base64.getDecoder().decode(b64);
      url = ""; // caller must upload bytes to storage
    } else {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Image provider returned neither URL nor bytes");
    }
    return new ImageOutcome(
        url,
        first.path("revised_prompt").asText(prompt),
        model,
        imageCfg.provider(),
        bytes,
        ct);
  }

  /**
   * Real OpenAI Images API edit ({@code POST /v1/images/edits}) using a source image URL + prompt.
   * Official models (Dec 2026): {@code gpt-image-2.5-sunburst} / {@code gpt-image-2.5-flare}. {@code
   * gpt-image-1} was shut down 23 Oct 2026.
   */
  public ImageOutcome editImage(
      String orgId,
      String userId,
      String preferredProvider,
      String modelOverride,
      String prompt,
      String sourceImageUrl,
      String size)
      throws Exception {
    if (sourceImageUrl == null || sourceImageUrl.isBlank()) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "referenceImageUrl is required for image_edit");
    }
    AiConfigResolver.ResolvedAi cfg = requireConfig(orgId, userId, preferredProvider).orElseThrow();
    String model =
        modelOverride != null && !modelOverride.isBlank() ? modelOverride : defaultImageModel;
    if (credentials.findCapability(cfg.provider(), model).isPresent()
        && !credentials.supportsCapability(cfg.provider(), model, "image_editing")
        && !credentials.supportsCapability(cfg.provider(), model, "image_generation")) {
      throw new ResponseStatusException(
          HttpStatus.UNPROCESSABLE_ENTITY,
          "AI_MODEL_CAPABILITY_UNSUPPORTED: selected model cannot edit images");
    }
    if (!"openai".equals(cfg.provider())
        && !"openrouter".equals(cfg.provider())
        && !"managed".equals(cfg.source())) {
      throw new ResponseStatusException(
          HttpStatus.UNPROCESSABLE_ENTITY,
          "AI_MODEL_CAPABILITY_UNSUPPORTED: image editing requires OpenAI");
    }
    String apiKey = resolveKey(cfg);
    // OpenAI Images edits: JSON body with images[].image_url (HTTPS or data URL).
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("model", model);
    body.put("prompt", prompt);
    body.put("images", List.of(Map.of("image_url", sourceImageUrl)));
    body.put("n", 1);
    if (size != null && !size.isBlank()) {
      body.put("size", size);
    }

    String endpoint =
        "openrouter".equals(cfg.provider())
            ? "https://openrouter.ai/api/v1/images/edits"
            : openAiApiBase + "/v1/images/edits";
    HttpRequest.Builder builder =
        HttpRequest.newBuilder()
            .uri(URI.create(endpoint))
            .timeout(Duration.ofSeconds(180))
            .header("Authorization", "Bearer " + apiKey)
            .header("Content-Type", "application/json");
    if ("openrouter".equals(cfg.provider())) {
      builder.header("HTTP-Referer", "https://leadorbit.app").header("X-Title", "LeadOrbit");
    }
    HttpResponse<String> response =
        HttpClient.newHttpClient()
            .send(
                builder
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                    .build(),
                HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() >= 300) {
      throw new ResponseStatusException(
          HttpStatus.BAD_GATEWAY,
          imageProviderError("Image edit provider error", response.statusCode(), response.body()));
    }
    JsonNode data = mapper.readTree(response.body()).path("data");
    if (!data.isArray() || data.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Image edit returned no data");
    }
    JsonNode first = data.get(0);
    String url = first.path("url").asText("");
    String b64 = first.path("b64_json").asText("");
    byte[] bytes;
    if (!url.isBlank()) {
      bytes = downloadBytes(url);
    } else if (!b64.isBlank()) {
      bytes = java.util.Base64.getDecoder().decode(b64);
      url = "";
    } else {
      throw new ResponseStatusException(
          HttpStatus.BAD_GATEWAY, "Image edit returned neither URL nor bytes");
    }
    return new ImageOutcome(
        url, first.path("revised_prompt").asText(prompt), model, cfg.provider(), bytes, "image/png");
  }

  /**
   * Maps legacy DALL·E portrait/landscape sizes the UI still sends onto GPT image standard sizes.
   * GPT image models accept {@code 1024x1024}, {@code 1536x1024}, {@code 1024x1536}, {@code auto}
   * (and some arbitrary WIDTHxHEIGHT); {@code 1792x1024}/{@code 1024x1792} are retired.
   */
  static String normalizeGptImageSize(String size) {
    if (size == null || size.isBlank()) {
      return "1024x1024";
    }
    String s = size.trim().toLowerCase();
    return switch (s) {
      case "1792x1024" -> "1536x1024";
      case "1024x1792" -> "1024x1536";
      case "256x256", "512x512" -> "1024x1024";
      default -> s;
    };
  }

  /** Prefer OpenAI {@code error.message}; sanitize secrets; keep short for UI. */
  static String imageProviderError(String label, int status, String body) {
    String detail = extractProviderErrorMessage(body);
    String raw =
        detail.isBlank()
            ? label + " HTTP " + status
            : label + " HTTP " + status + ": " + detail;
    return com.leadorbit.web.ErrorSanitizer.sanitize(raw);
  }

  static String extractProviderErrorMessage(String body) {
    if (body == null || body.isBlank()) {
      return "";
    }
    try {
      JsonNode err =
          new ObjectMapper().readTree(body).path("error").path("message");
      if (err.isTextual() && !err.asText().isBlank()) {
        String msg = err.asText().trim();
        return msg.length() > 220 ? msg.substring(0, 220) + "…" : msg;
      }
    } catch (Exception ignored) {
      // fall through to truncated raw body
    }
    String trimmed = body.trim().replaceAll("\\s+", " ");
    return trimmed.length() > 220 ? trimmed.substring(0, 220) + "…" : trimmed;
  }

  private static String truncateBody(String body) {
    return extractProviderErrorMessage(body);
  }

  public List<Map<String, Object>> parseCreativeItems(String json) throws Exception {
    JsonNode root = mapper.readTree(json);
    JsonNode items = root.path("items");
    if (!items.isArray()) {
      items = root.path("variations");
    }
    List<Map<String, Object>> out = new ArrayList<>();
    int i = 1;
    for (JsonNode n : items) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("id", "ai-" + i++);
      item.put("primaryText", n.path("primaryText").asText(n.path("primary_text").asText("")));
      item.put("headline", n.path("headline").asText(""));
      item.put("description", n.path("description").asText(""));
      item.put("callToAction", n.path("callToAction").asText(n.path("cta").asText("LEARN_MORE")));
      item.put("concept", n.path("concept").asText(""));
      out.add(item);
    }
    return out;
  }

  private String resolveKey(AiConfigResolver.ResolvedAi cfg) {
    if ("__platform__".equals(cfg.apiKey()) || "managed".equals(cfg.source())) {
      if (platformOpenAiKey.isBlank()) {
        throw new ResponseStatusException(HttpStatus.FAILED_DEPENDENCY, "AI_CONFIGURATION_REQUIRED");
      }
      return platformOpenAiKey;
    }
    return cfg.apiKey();
  }

  private String defaultModelFor(AiConfigResolver.ResolvedAi cfg, boolean image) {
    if (image) return defaultImageModel;
    if ("openrouter".equals(cfg.provider())) return "openai/gpt-4o-mini";
    if ("anthropic".equals(cfg.provider())) return "claude-3-5-haiku-latest";
    if ("google".equals(cfg.provider())) return "gemini-2.0-flash";
    return defaultChatModel;
  }

  private ChatOutcome chatOpenAiCompatible(
      String apiKey,
      String endpoint,
      String model,
      String system,
      String userPrompt,
      boolean openRouter,
      String provider)
      throws Exception {
    String payload =
        mapper.writeValueAsString(
            Map.of(
                "model",
                model,
                "temperature",
                0.6,
                "response_format",
                Map.of("type", "json_object"),
                "messages",
                List.of(
                    Map.of("role", "system", "content", system),
                    Map.of("role", "user", "content", userPrompt))));
    HttpRequest.Builder builder =
        HttpRequest.newBuilder()
            .uri(URI.create(endpoint))
            .timeout(Duration.ofSeconds(60))
            .header("Authorization", "Bearer " + apiKey)
            .header("Content-Type", "application/json");
    if (openRouter) {
      builder.header("HTTP-Referer", "https://leadorbit.app").header("X-Title", "LeadOrbit");
    }
    HttpResponse<String> response =
        HttpClient.newHttpClient()
            .send(builder.POST(HttpRequest.BodyPublishers.ofString(payload)).build(), HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() == 429) {
      throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Provider rate limited");
    }
    if (response.statusCode() >= 300) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Provider error HTTP " + response.statusCode());
    }
    JsonNode root = mapper.readTree(response.body());
    String content = root.path("choices").path(0).path("message").path("content").asText("");
    int prompt = root.path("usage").path("prompt_tokens").asInt(0);
    int completion = root.path("usage").path("completion_tokens").asInt(0);
    return new ChatOutcome(content, prompt, completion, model, provider);
  }

  private ChatOutcome chatAnthropic(
      String apiKey, String model, String system, String userPrompt, String provider) throws Exception {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("model", model);
    body.put("max_tokens", 2048);
    body.put("system", system + " Respond with valid JSON only.");
    body.put("messages", List.of(Map.of("role", "user", "content", userPrompt)));
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(URI.create("https://api.anthropic.com/v1/messages"))
            .timeout(Duration.ofSeconds(60))
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
            .build();
    HttpResponse<String> response =
        HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() == 429) {
      throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Provider rate limited");
    }
    if (response.statusCode() >= 300) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Anthropic error HTTP " + response.statusCode());
    }
    JsonNode root = mapper.readTree(response.body());
    String content = root.path("content").path(0).path("text").asText("");
    int prompt = root.path("usage").path("input_tokens").asInt(0);
    int completion = root.path("usage").path("output_tokens").asInt(0);
    return new ChatOutcome(content, prompt, completion, model, provider);
  }

  private ChatOutcome chatGemini(
      String apiKey, String model, String system, String userPrompt, String provider) throws Exception {
    String url =
        "https://generativelanguage.googleapis.com/v1beta/models/"
            + model
            + ":generateContent?key="
            + apiKey;
    Map<String, Object> body =
        Map.of(
            "system_instruction",
            Map.of("parts", List.of(Map.of("text", system + " Respond with valid JSON only."))),
            "contents",
            List.of(Map.of("parts", List.of(Map.of("text", userPrompt)))));
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(URI.create(url))
            .timeout(Duration.ofSeconds(60))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
            .build();
    HttpResponse<String> response =
        HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() == 429) {
      throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Provider rate limited");
    }
    if (response.statusCode() >= 300) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Gemini error HTTP " + response.statusCode());
    }
    JsonNode root = mapper.readTree(response.body());
    String content =
        root.path("candidates").path(0).path("content").path("parts").path(0).path("text").asText("");
    return new ChatOutcome(content, 0, 0, model, provider);
  }

  private static byte[] downloadBytes(String url) throws Exception {
    HttpResponse<byte[]> response =
        HttpClient.newHttpClient()
            .send(
                HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
    if (response.statusCode() >= 300) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Failed to download generated image");
    }
    return response.body();
  }
}
