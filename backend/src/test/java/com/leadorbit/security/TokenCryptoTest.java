package com.leadorbit.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TokenCryptoTest {

  @Test
  void encryptDecryptRoundTrip() {
    TokenCrypto crypto = new TokenCrypto("unit-test-encryption-key-32bytes!!", "fallback");
    assertTrue(crypto.isConfigured());
    String sealed = crypto.encrypt("meta-user-token-abc");
    assertTrue(sealed.startsWith(TokenCrypto.PREFIX));
    assertEquals("meta-user-token-abc", crypto.decrypt(sealed));
  }

  @Test
  void plaintextLegacyStillReadable() {
    TokenCrypto crypto = new TokenCrypto("unit-test-encryption-key-32bytes!!", "fallback");
    assertEquals("plain-legacy", crypto.decrypt("plain-legacy"));
  }

  @Test
  void withoutDedicatedKeyUsesFallbackButReportsNotConfigured() {
    TokenCrypto crypto = new TokenCrypto("", "fallback-secret-key-material!!!!");
    assertFalse(crypto.isConfigured());
    String sealed = crypto.encrypt("x");
    assertEquals("x", crypto.decrypt(sealed));
  }
}
