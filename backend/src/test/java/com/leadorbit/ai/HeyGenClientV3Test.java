package com.leadorbit.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HeyGenClientV3Test {

  private HttpServer server;
  private String base;
  private final AtomicInteger videoPolls = new AtomicInteger();

  @BeforeEach
  void start() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/v3/avatars",
        exchange -> {
          if ("POST".equals(exchange.getRequestMethod())) {
            byte[] body =
                """
                {"avatar_item":{"id":"av_photo_1","status":"ready"}}
                """
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
              os.write(body);
            }
          } else {
            exchange.sendResponseHeaders(405, -1);
          }
        });
    server.createContext(
        "/v3/avatars/av_photo_1",
        exchange -> {
          byte[] body =
              """
              {"avatar_item":{"id":"av_photo_1","status":"ready"}}
              """
                  .getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, body.length);
          try (OutputStream os = exchange.getResponseBody()) {
            os.write(body);
          }
        });
    server.createContext(
        "/v3/videos",
        exchange -> {
          if ("POST".equals(exchange.getRequestMethod())) {
            byte[] body =
                """
                {"data":{"video_id":"vid_99","status":"waiting"}}
                """
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
              os.write(body);
            }
          } else {
            exchange.sendResponseHeaders(405, -1);
          }
        });
    server.createContext(
        "/v3/videos/vid_99",
        exchange -> {
          int n = videoPolls.incrementAndGet();
          String json =
              n < 2
                  ? "{\"data\":{\"id\":\"vid_99\",\"status\":\"processing\"}}"
                  : "{\"data\":{\"id\":\"vid_99\",\"status\":\"completed\",\"video_url\":\"https://cdn.example/out.mp4\"}}";
          byte[] body = json.getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, body.length);
          try (OutputStream os = exchange.getResponseBody()) {
            os.write(body);
          }
        });
    server.start();
    base = "http://127.0.0.1:" + server.getAddress().getPort();
  }

  @AfterEach
  void stop() {
    if (server != null) server.stop(0);
  }

  @Test
  void refusesWithoutKey() {
    HeyGenClient client = new HeyGenClient("", base, new ObjectMapper());
    assertFalse(client.configured());
    assertThrows(
        IllegalStateException.class,
        () -> client.createPhotoAvatar("Alex", "https://example.com/a.jpg"));
  }

  @Test
  void httpFailureMapsInsufficientCreditClearly() {
    String msg =
        HeyGenClient.httpFailure(
            402,
            "{\"error\":{\"code\":\"insufficient_credit\",\"message\":\"Insufficient credit.\"}}");
    assertTrue(msg.contains("insufficient API credits"));
    assertTrue(msg.contains("402"));
    assertFalse(msg.contains("request_id"));
  }

  @Test
  void httpFailureMapsMissingVoiceIdClearly() {
    String msg =
        HeyGenClient.httpFailure(
            400,
            "{\"error\":{\"code\":\"invalid_parameter\",\"message\":\"voice_id is required: this avatar has no default voice configured.\"}}");
    assertTrue(msg.toLowerCase().contains("voice_id"));
  }

  @Test
  void generateAvatarVideoRequiresVoiceId() {
    HeyGenClient client = new HeyGenClient("test-key", base, new ObjectMapper());
    IllegalStateException ex =
        assertThrows(
            IllegalStateException.class,
            () -> client.generateAvatarVideo("av_photo_1", "Hello", null, "9:16"));
    assertTrue(ex.getMessage().toLowerCase().contains("voice_id"));
  }

  @Test
  void createAvatarAndPollVideoViaV3() throws Exception {
    HeyGenClient client = new HeyGenClient("test-key", base, new ObjectMapper());
    assertTrue(client.configured());
    var avatar = client.createPhotoAvatar("Alex", "https://example.com/a.jpg");
    assertEquals("av_photo_1", avatar.avatarId());
    assertEquals("ready", avatar.status());

    var started = client.generateAvatarVideo("av_photo_1", "Hello property hunters", "voice_1", "9:16");
    assertEquals("vid_99", started.videoId());

    var mid = client.getVideoStatus("vid_99");
    assertEquals("processing", mid.status());
    var done = client.getVideoStatus("vid_99");
    assertEquals("completed", done.status());
    assertEquals("https://cdn.example/out.mp4", done.videoUrl());
  }
}
