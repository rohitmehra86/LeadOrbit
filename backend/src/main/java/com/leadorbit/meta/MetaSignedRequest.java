package com.leadorbit.meta;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Verifies Meta Facebook Login {@code signed_request} payloads (HMAC-SHA256). */
public final class MetaSignedRequest {

  public record Parsed(String userId, String algorithm, JsonNode payload) {}

  private MetaSignedRequest() {}

  public static Optional<Parsed> parse(String signedRequest, String appSecret, ObjectMapper mapper) {
    if (signedRequest == null || signedRequest.isBlank() || appSecret == null || appSecret.isBlank()) {
      return Optional.empty();
    }
    String[] parts = signedRequest.split("\\.", 2);
    if (parts.length != 2) {
      return Optional.empty();
    }
    try {
      byte[] expectedSig = base64UrlDecode(parts[0]);
      byte[] payloadBytes = base64UrlDecode(parts[1]);
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      byte[] actualSig = mac.doFinal(parts[1].getBytes(StandardCharsets.UTF_8));
      if (!constantTimeEquals(expectedSig, actualSig)) {
        return Optional.empty();
      }
      JsonNode payload = mapper.readTree(payloadBytes);
      String algorithm = text(payload.path("algorithm"));
      if (algorithm != null && !"HMAC-SHA256".equalsIgnoreCase(algorithm)) {
        return Optional.empty();
      }
      String userId = text(payload.path("user_id"));
      if (userId == null) {
        return Optional.empty();
      }
      return Optional.of(new Parsed(userId, algorithm == null ? "HMAC-SHA256" : algorithm, payload));
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  /** Build a signed_request for tests. */
  public static String signForTest(String appSecret, String jsonPayload) {
    try {
      String encodedPayload =
          Base64.getUrlEncoder().withoutPadding().encodeToString(jsonPayload.getBytes(StandardCharsets.UTF_8));
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      byte[] sig = mac.doFinal(encodedPayload.getBytes(StandardCharsets.UTF_8));
      String encodedSig = Base64.getUrlEncoder().withoutPadding().encodeToString(sig);
      return encodedSig + "." + encodedPayload;
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static byte[] base64UrlDecode(String value) {
    String normalized = value.replace('-', '+').replace('_', '/');
    int pad = (4 - (normalized.length() % 4)) % 4;
    normalized = normalized + "=".repeat(pad);
    return Base64.getDecoder().decode(normalized);
  }

  private static boolean constantTimeEquals(byte[] a, byte[] b) {
    if (a == null || b == null || a.length != b.length) {
      return false;
    }
    int result = 0;
    for (int i = 0; i < a.length; i++) {
      result |= a[i] ^ b[i];
    }
    return result == 0;
  }

  private static String text(JsonNode n) {
    if (n == null || n.isMissingNode() || n.isNull()) {
      return null;
    }
    String t = n.asText();
    return t == null || t.isBlank() ? null : t;
  }
}
