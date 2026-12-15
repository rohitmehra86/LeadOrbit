package com.leadorbit.ai;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.store.AiCredentialStore;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.web.server.ResponseStatusException;

class ProviderAiGatewayImageGenerateTest {

  private HttpServer server;

  @AfterEach
  void stop() {
    if (server != null) server.stop(0);
  }

  @Test
  void normalizeGptImageSizeMapsLegacyDalleSizes() {
    assertEquals("1024x1024", ProviderAiGateway.normalizeGptImageSize(null));
    assertEquals("1024x1024", ProviderAiGateway.normalizeGptImageSize(""));
    assertEquals("1536x1024", ProviderAiGateway.normalizeGptImageSize("1792x1024"));
    assertEquals("1024x1536", ProviderAiGateway.normalizeGptImageSize("1024x1792"));
    assertEquals("1024x1024", ProviderAiGateway.normalizeGptImageSize("1024x1024"));
  }

  @Test
  void imageProviderErrorExtractsOpenAiMessageAndRedactsKeys() {
    String msg =
        ProviderAiGateway.imageProviderError(
            "Image provider error",
            400,
            "{\"error\":{\"message\":\"Unknown parameter: 'response_format'.\",\"type\":\"invalid_request_error\"}}");
    assertTrue(msg.contains("Unknown parameter"));
    assertTrue(msg.contains("HTTP 400"));
    assertFalse(msg.contains("sk-proj-secretvalue0123456789abcdefghijklmnop"));

    String redacted =
        ProviderAiGateway.imageProviderError(
            "Image provider error",
            401,
            "{\"error\":{\"message\":\"Incorrect API key provided: sk-proj-secretvalue0123456789abcdefghijklmnop.\"}}");
    assertTrue(redacted.contains("[REDACTED_API_KEY]") || redacted.contains("[REDACTED]"));
    assertFalse(redacted.contains("sk-proj-secretvalue0123456789abcdefghijklmnop"));
  }

  @Test
  void generateImageUsesByokKeyOmitsResponseFormatAndDecodesB64() throws Exception {
    AtomicReference<String> capturedBody = new AtomicReference<>();
    AtomicReference<String> auth = new AtomicReference<>();
    byte[] png = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A};
    String b64 = Base64.getEncoder().encodeToString(png);

    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/v1/images/generations",
        exchange -> {
          auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
          capturedBody.set(
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
          byte[] body =
              ("{\"data\":[{\"b64_json\":\"" + b64 + "\",\"revised_prompt\":\"ok\"}]}")
                  .getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, body.length);
          try (OutputStream os = exchange.getResponseBody()) {
            os.write(body);
          }
        });
    server.start();
    String base = "http://127.0.0.1:" + server.getAddress().getPort();

    ProviderAiGateway gateway = gatewayWithByok(base, "sk-org-byok-test-key");

    var out =
        gateway.generateImage(
            "org1", "user1", "openai", null, "daylight premium interior", "1792x1024");

    assertEquals("Bearer sk-org-byok-test-key", auth.get());
    assertTrue(capturedBody.get().contains("\"model\":\"gpt-image-2.5-sunburst\""));
    assertTrue(capturedBody.get().contains("\"size\":\"1536x1024\""));
    assertFalse(capturedBody.get().contains("response_format"));
    assertEquals("gpt-image-2.5-sunburst", out.model());
    assertEquals("openai", out.provider());
    assertArrayEquals(png, out.bytes());
  }

  @Test
  void generateImageSurfacesProviderHttp400Detail() throws Exception {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/v1/images/generations",
        exchange -> {
          byte[] body =
              "{\"error\":{\"message\":\"Unknown parameter: 'response_format'.\",\"type\":\"invalid_request_error\"}}"
                  .getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(400, body.length);
          try (OutputStream os = exchange.getResponseBody()) {
            os.write(body);
          }
        });
    server.start();
    String base = "http://127.0.0.1:" + server.getAddress().getPort();

    ProviderAiGateway gateway = gatewayWithByok(base, "sk-org-byok-test-key");
    ResponseStatusException ex =
        assertThrows(
            ResponseStatusException.class,
            () ->
                gateway.generateImage(
                    "org1", "user1", "openai", "gpt-image-2.5-sunburst", "prompt", "1024x1024"));
    assertEquals(502, ex.getStatusCode().value());
    assertTrue(ex.getReason().contains("HTTP 400"));
    assertTrue(ex.getReason().contains("response_format"));
  }

  @Test
  void generateImageRejectsUnsupportedCapabilityWhenRegistryKnowsModel() {
    AiConfigResolver resolver = Mockito.mock(AiConfigResolver.class);
    AiCredentialStore credentials = Mockito.mock(AiCredentialStore.class);
    when(resolver.resolve(any(), any(), any()))
        .thenReturn(
            Optional.of(
                new AiConfigResolver.ResolvedAi("openai", "sk-test", "organization", "cred-1")));
    when(credentials.findCapability("openai", "gpt-4o-mini"))
        .thenReturn(Optional.of(java.util.Map.of("imageGeneration", false)));
    when(credentials.supportsCapability("openai", "gpt-4o-mini", "image_generation"))
        .thenReturn(false);

    ProviderAiGateway gateway =
        new ProviderAiGateway(
            new ObjectMapper(),
            resolver,
            credentials,
            "",
            "gpt-4o-mini",
            "gpt-image-2.5-sunburst",
            "https://api.openai.com");

    ResponseStatusException ex =
        assertThrows(
            ResponseStatusException.class,
            () ->
                gateway.generateImage(
                    "org1", "user1", "openai", "gpt-4o-mini", "prompt", "1024x1024"));
    assertEquals(422, ex.getStatusCode().value());
    assertTrue(ex.getReason().contains("AI_MODEL_CAPABILITY_UNSUPPORTED"));
  }

  private static ProviderAiGateway gatewayWithByok(String apiBase, String byokKey) {
    AiConfigResolver resolver = Mockito.mock(AiConfigResolver.class);
    AiCredentialStore credentials = Mockito.mock(AiCredentialStore.class);
    when(resolver.resolve(any(), any(), any()))
        .thenReturn(
            Optional.of(
                new AiConfigResolver.ResolvedAi("openai", byokKey, "organization", "cred-1")));
    when(credentials.findCapability(any(), any())).thenReturn(Optional.empty());
    return new ProviderAiGateway(
        new ObjectMapper(),
        resolver,
        credentials,
        "",
        "gpt-4o-mini",
        "gpt-image-2.5-sunburst",
        apiBase);
  }
}
