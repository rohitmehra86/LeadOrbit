package com.leadorbit.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class OpenAiClient {

  public record ChatResult(String content, int promptTokens, int completionTokens, String model) {}

  public record ImageResult(String url, String revisedPrompt) {}

  private final ObjectMapper mapper;
  private final String apiKey;
  private final String chatModel;
  private final String imageModel;

  public OpenAiClient(
      ObjectMapper mapper,
      @Value("${leadorbit.openai.api-key:}") String apiKey,
      @Value("${leadorbit.openai.model:gpt-4o-mini}") String chatModel,
      @Value("${leadorbit.openai.image-model:gpt-image-2.5-sunburst}") String imageModel) {
    this.mapper = mapper;
    this.apiKey = apiKey == null ? "" : apiKey.trim();
    this.chatModel = chatModel;
    this.imageModel = imageModel;
  }

  public boolean configured() {
    return !apiKey.isBlank();
  }

  public String model() {
    return chatModel;
  }

  public Optional<ChatResult> chatJson(String system, String userPrompt) throws Exception {
    if (!configured()) {
      return Optional.empty();
    }
    String payload =
        mapper.writeValueAsString(
            Map.of(
                "model",
                chatModel,
                "temperature",
                0.5,
                "response_format",
                Map.of("type", "json_object"),
                "messages",
                List.of(
                    Map.of("role", "system", "content", system),
                    Map.of("role", "user", "content", userPrompt))));
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(URI.create("https://api.openai.com/v1/chat/completions"))
            .timeout(Duration.ofSeconds(60))
            .header("Authorization", "Bearer " + apiKey)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(payload))
            .build();
    HttpResponse<String> response =
        HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() >= 300) {
      return Optional.empty();
    }
    JsonNode root = mapper.readTree(response.body());
    String content = root.path("choices").path(0).path("message").path("content").asText("");
    if (content.isBlank()) {
      return Optional.empty();
    }
    int prompt = root.path("usage").path("prompt_tokens").asInt(0);
    int completion = root.path("usage").path("completion_tokens").asInt(0);
    return Optional.of(new ChatResult(content, prompt, completion, chatModel));
  }

  /**
   * Attempts OpenAI image generation. Returns empty if not configured or provider fails — never
   * fabricates a fake image URL.
   */
  public Optional<ImageResult> generateImage(String prompt, String size) throws Exception {
    if (!configured()) {
      return Optional.empty();
    }
    String payload =
        mapper.writeValueAsString(
            Map.of(
                "model",
                imageModel,
                "prompt",
                prompt,
                "size",
                size == null || size.isBlank() ? "1024x1024" : size,
                "n",
                1));
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(URI.create("https://api.openai.com/v1/images/generations"))
            .timeout(Duration.ofSeconds(90))
            .header("Authorization", "Bearer " + apiKey)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(payload))
            .build();
    HttpResponse<String> response =
        HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() >= 300) {
      return Optional.empty();
    }
    JsonNode data = mapper.readTree(response.body()).path("data");
    if (!data.isArray() || data.isEmpty()) {
      return Optional.empty();
    }
    JsonNode first = data.get(0);
    String url = first.path("url").asText("");
    if (url.isBlank()) {
      // Some models return b64_json only — surface as failure rather than fake URL.
      return Optional.empty();
    }
    return Optional.of(new ImageResult(url, first.path("revised_prompt").asText(prompt)));
  }
}
