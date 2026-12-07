package com.leadorbit.meta;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MetaGraphUrlEncodingTest {

  @Test
  void instagramFieldExpansionIsUriSafe() {
    String fields = "instagram_business_account{id,username}";
    String query = "fields=" + URLEncoder.encode(fields, StandardCharsets.UTF_8);
    String url = "https://graph.facebook.com/v21.0/1389194257614573?" + query;

    // Raw braces must never reach URI.create — that is the staging Illegal character failure.
    assertFalse(url.contains("{"));
    assertFalse(url.contains("}"));
    assertTrue(url.contains("%7B") && url.contains("%7D"));
    URI.create(url); // must not throw
  }

  @Test
  void businessFieldExpansionIsUriSafe() {
    String fields = "business{id,name}";
    String encoded =
        URLEncoder.encode("fields", StandardCharsets.UTF_8)
            + "="
            + URLEncoder.encode(fields, StandardCharsets.UTF_8);
    URI.create("https://graph.facebook.com/v21.0/act_1?" + encoded);
  }

  @Test
  void mapEncodeMatchesUrlEncoderForBraces() {
    String value = "instagram_business_account{id,username}";
    String expected = URLEncoder.encode(value, StandardCharsets.UTF_8);
    assertTrue(expected.contains("%7B"));
    assertEqualsSafe(Map.of("fields", value), "fields=" + expected);
  }

  private static void assertEqualsSafe(Map<String, String> q, String expected) {
    StringBuilder sb = new StringBuilder();
    for (Map.Entry<String, String> e : q.entrySet()) {
      if (sb.length() > 0) sb.append('&');
      sb.append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8))
          .append('=')
          .append(URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8));
    }
    org.junit.jupiter.api.Assertions.assertEquals(expected, sb.toString());
  }
}
