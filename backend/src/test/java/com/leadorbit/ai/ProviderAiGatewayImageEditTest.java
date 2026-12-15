package com.leadorbit.ai;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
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

class ProviderAiGatewayImageEditTest {

  private HttpServer server;

  @AfterEach
  void stop() {
    if (server != null) server.stop(0);
  }

  @Test
  void editImageRequiresReferenceUrl() {
    AiConfigResolver resolver = Mockito.mock(AiConfigResolver.class);
    AiCredentialStore credentials = Mockito.mock(AiCredentialStore.class);
    when(resolver.resolve(any(), any(), any()))
        .thenReturn(
            Optional.of(
                new AiConfigResolver.ResolvedAi("openai", "sk-test", "byok", "cred-1")));
    when(credentials.findCapability(any(), any())).thenReturn(Optional.empty());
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
                gateway.editImage(
                    "org1", "user1", "openai", null, "make brighter", "  ", "1024x1024"));
    assertEquals(400, ex.getStatusCode().value());
  }

  @Test
  void editImagePostsOfficialEditsEndpointAndDecodesB64() throws Exception {
    AtomicReference<String> capturedBody = new AtomicReference<>();
    AtomicReference<String> auth = new AtomicReference<>();
    byte[] png = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A};
    String b64 = Base64.getEncoder().encodeToString(png);

    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/v1/images/edits",
        exchange -> {
          auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
          capturedBody.set(
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
          byte[] body =
              ("{\"data\":[{\"b64_json\":\"" + b64 + "\",\"revised_prompt\":\"edited\"}]}")
                  .getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, body.length);
          try (OutputStream os = exchange.getResponseBody()) {
            os.write(body);
          }
        });
    server.start();
    String base = "http://127.0.0.1:" + server.getAddress().getPort();

    AiConfigResolver resolver = Mockito.mock(AiConfigResolver.class);
    AiCredentialStore credentials = Mockito.mock(AiCredentialStore.class);
    when(resolver.resolve(any(), any(), any()))
        .thenReturn(
            Optional.of(
                new AiConfigResolver.ResolvedAi("openai", "sk-test", "byok", "cred-1")));
    when(credentials.findCapability(any(), any())).thenReturn(Optional.empty());

    ProviderAiGateway gateway =
        new ProviderAiGateway(
            new ObjectMapper(),
            resolver,
            credentials,
            "",
            "gpt-4o-mini",
            "gpt-image-2.5-sunburst",
            base);

    var out =
        gateway.editImage(
            "org1",
            "user1",
            "openai",
            null,
            "Brighten the living room",
            "https://cdn.example/property.jpg",
            "1024x1024");

    assertEquals("Bearer sk-test", auth.get());
    assertTrue(capturedBody.get().contains("\"model\":\"gpt-image-2.5-sunburst\""));
    assertTrue(capturedBody.get().contains("\"image_url\":\"https://cdn.example/property.jpg\""));
    assertTrue(capturedBody.get().contains("Brighten the living room"));
    assertEquals("gpt-image-2.5-sunburst", out.model());
    assertEquals("openai", out.provider());
    assertArrayEquals(png, out.bytes());
  }
}
