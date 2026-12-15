package com.leadorbit.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:lo_heygen_wh;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
      "leadorbit.api-auth-required=true",
      "leadorbit.token-encryption-key=test-token-encryption-key-32b!!",
      "leadorbit.heygen.webhook-secret=test-heygen-webhook-secret"
    })
class HeyGenWebhookControllerTest {

  @Autowired MockMvc mvc;

  @Test
  void rejectsMissingAndBadSignatures() throws Exception {
    byte[] body =
        "{\"event_type\":\"avatar_video.success\",\"event_data\":{\"callback_id\":\"x\",\"video_id\":\"v1\"}}"
            .getBytes(StandardCharsets.UTF_8);
    mvc.perform(
            post("/api/v1/webhooks/heygen")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isBadRequest());

    mvc.perform(
            post("/api/v1/webhooks/heygen")
                .contentType(MediaType.APPLICATION_JSON)
                .header("signature", "deadbeef")
                .header("x-heygen-event-id", "evt-1")
                .content(body))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void acceptsValidSignatureAndDedupesEvents() throws Exception {
    byte[] body =
        "{\"event_type\":\"avatar_video.success\",\"event_data\":{\"callback_id\":\"missing-job\",\"video_id\":\"v1\",\"url\":\"\"}}"
            .getBytes(StandardCharsets.UTF_8);
    String sig = hmacHex("test-heygen-webhook-secret", body);

    mvc.perform(
            post("/api/v1/webhooks/heygen")
                .contentType(MediaType.APPLICATION_JSON)
                .header("signature", sig)
                .header("x-heygen-event-id", "evt-dedupe-1")
                .content(body))
        .andExpect(status().isOk())
        .andExpect(content().string("ok"));

    mvc.perform(
            post("/api/v1/webhooks/heygen")
                .contentType(MediaType.APPLICATION_JSON)
                .header("signature", sig)
                .header("x-heygen-event-id", "evt-dedupe-1")
                .content(body))
        .andExpect(status().isOk())
        .andExpect(content().string("duplicate"));
  }

  private static String hmacHex(String secret, byte[] body) throws Exception {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    return HexFormat.of().formatHex(mac.doFinal(body));
  }
}
