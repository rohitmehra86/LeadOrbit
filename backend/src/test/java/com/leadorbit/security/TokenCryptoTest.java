package com.leadorbit.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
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

  @Test
  void boundEncryptDecryptRoundTrip() {
    TokenCrypto crypto = new TokenCrypto("unit-test-encryption-key-32bytes!!", "fallback");
    String aad = TokenCrypto.metaPageTokenAad("org-a", "page-1");
    String sealed = crypto.encryptBound("page-access-token", aad);
    assertTrue(sealed.startsWith(TokenCrypto.PREFIX_BOUND));
    assertEquals("page-access-token", crypto.decryptBound(sealed, aad));
  }

  @Test
  void boundDecryptRejectsWrongAad() {
    TokenCrypto crypto = new TokenCrypto("unit-test-encryption-key-32bytes!!", "fallback");
    String sealed =
        crypto.encryptBound("page-access-token", TokenCrypto.metaPageTokenAad("org-a", "page-1"));
    assertThrows(
        IllegalStateException.class,
        () -> crypto.decryptBound(sealed, TokenCrypto.metaPageTokenAad("org-b", "page-1")));
  }

  @Test
  void boundCiphertextRejectedByUnboundDecrypt() {
    TokenCrypto crypto = new TokenCrypto("unit-test-encryption-key-32bytes!!", "fallback");
    String sealed =
        crypto.encryptBound("page-access-token", TokenCrypto.metaPageTokenAad("org-a", "page-1"));
    assertThrows(IllegalStateException.class, () -> crypto.decrypt(sealed));
  }

  @Test
  void userAndPageTokensRemainDistinguishableByPrefix() {
    TokenCrypto crypto = new TokenCrypto("unit-test-encryption-key-32bytes!!", "fallback");
    String user = crypto.encrypt("user-oauth-token");
    String page =
        crypto.encryptBound("page-token", TokenCrypto.metaPageTokenAad("org", "page"));
    assertTrue(user.startsWith(TokenCrypto.PREFIX));
    assertTrue(page.startsWith(TokenCrypto.PREFIX_BOUND));
    assertFalse(user.startsWith(TokenCrypto.PREFIX_BOUND));
  }
}
