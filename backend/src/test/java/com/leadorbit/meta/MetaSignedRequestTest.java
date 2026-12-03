package com.leadorbit.meta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class MetaSignedRequestTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void verifiesValidSignedRequest() {
    String secret = "test-app-secret";
    String signed =
        MetaSignedRequest.signForTest(secret, "{\"algorithm\":\"HMAC-SHA256\",\"user_id\":\"99\"}");
    var parsed = MetaSignedRequest.parse(signed, secret, mapper);
    assertTrue(parsed.isPresent());
    assertEquals("99", parsed.get().userId());
  }

  @Test
  void rejectsTamperedPayload() {
    String secret = "test-app-secret";
    String signed =
        MetaSignedRequest.signForTest(secret, "{\"algorithm\":\"HMAC-SHA256\",\"user_id\":\"99\"}");
    String tampered = signed.substring(0, signed.length() - 2) + "xx";
    assertTrue(MetaSignedRequest.parse(tampered, secret, mapper).isEmpty());
  }

  @Test
  void rejectsWrongSecret() {
    String signed =
        MetaSignedRequest.signForTest(
            "right-secret", "{\"algorithm\":\"HMAC-SHA256\",\"user_id\":\"99\"}");
    assertTrue(MetaSignedRequest.parse(signed, "wrong-secret", mapper).isEmpty());
  }
}
