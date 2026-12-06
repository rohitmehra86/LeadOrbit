package com.leadorbit.security;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * AES-GCM encryption for secrets at rest (Meta tokens, OAuth pending, AI keys).
 *
 * <ul>
 *   <li>{@code enc:v1:} — GCM without AAD (legacy user tokens / pending OAuth)
 *   <li>{@code enc:v2:} — GCM with authenticated associated data (bound context)
 * </ul>
 *
 * Plaintext legacy rows are still readable by {@link #decrypt(String)}.
 */
@Component
public class TokenCrypto {

  public static final String PREFIX = "enc:v1:";
  public static final String PREFIX_BOUND = "enc:v2:";

  private final SecretKey key;
  private final boolean enabled;
  private final SecureRandom random = new SecureRandom();

  public TokenCrypto(
      @Value("${leadorbit.token-encryption-key:}") String configuredKey,
      @Value("${leadorbit.jwt.secret:leadorbit-dev-secret-change-me-32chars!!}") String jwtFallback) {
    String material =
        configuredKey == null || configuredKey.isBlank() ? jwtFallback : configuredKey.trim();
    this.enabled = configuredKey != null && !configuredKey.isBlank();
    try {
      MessageDigest sha = MessageDigest.getInstance("SHA-256");
      byte[] digest = sha.digest(material.getBytes(StandardCharsets.UTF_8));
      this.key = new SecretKeySpec(digest, "AES");
    } catch (Exception e) {
      throw new IllegalStateException("Unable to initialize TokenCrypto", e);
    }
  }

  public boolean isConfigured() {
    return enabled;
  }

  /** AAD context for Meta Page tokens: org + page + provider kind. */
  public static String metaPageTokenAad(String orgId, String pageId) {
    return "org="
        + nullToEmpty(orgId)
        + "|page="
        + nullToEmpty(pageId)
        + "|provider=meta|kind=page_access_token";
  }

  public String encrypt(String plaintext) {
    return seal(plaintext, null, PREFIX);
  }

  public String encryptBound(String plaintext, String aad) {
    if (aad == null || aad.isBlank()) {
      throw new IllegalArgumentException("AAD context required for bound encryption");
    }
    return seal(plaintext, aad, PREFIX_BOUND);
  }

  public String decrypt(String stored) {
    if (stored == null || stored.isBlank()) {
      return stored;
    }
    if (stored.startsWith(PREFIX_BOUND)) {
      throw new IllegalStateException("Bound ciphertext requires decryptBound with matching AAD");
    }
    if (!stored.startsWith(PREFIX)) {
      return stored; // legacy plaintext
    }
    return open(stored.substring(PREFIX.length()), null);
  }

  public String decryptBound(String stored, String aad) {
    if (stored == null || stored.isBlank()) {
      return stored;
    }
    if (!stored.startsWith(PREFIX_BOUND)) {
      // Allow reading legacy unbound page tokens if any
      return decrypt(stored);
    }
    if (aad == null || aad.isBlank()) {
      throw new IllegalArgumentException("AAD context required for bound decryption");
    }
    return open(stored.substring(PREFIX_BOUND.length()), aad);
  }

  private String seal(String plaintext, String aad, String prefix) {
    if (plaintext == null || plaintext.isBlank()) {
      return plaintext;
    }
    if (plaintext.startsWith(PREFIX) || plaintext.startsWith(PREFIX_BOUND)) {
      return plaintext;
    }
    try {
      byte[] iv = new byte[12];
      random.nextBytes(iv);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
      if (aad != null) {
        cipher.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
      }
      byte[] cipherText = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
      ByteBuffer buf = ByteBuffer.allocate(iv.length + cipherText.length);
      buf.put(iv);
      buf.put(cipherText);
      return prefix + Base64.getEncoder().encodeToString(buf.array());
    } catch (Exception e) {
      throw new IllegalStateException("Token encryption failed", e);
    }
  }

  private String open(String b64, String aad) {
    try {
      byte[] all = Base64.getDecoder().decode(b64);
      byte[] iv = new byte[12];
      byte[] cipherText = new byte[all.length - 12];
      System.arraycopy(all, 0, iv, 0, 12);
      System.arraycopy(all, 12, cipherText, 0, cipherText.length);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
      if (aad != null) {
        cipher.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
      }
      return new String(cipher.doFinal(cipherText), StandardCharsets.UTF_8);
    } catch (Exception e) {
      throw new IllegalStateException("Token decryption failed", e);
    }
  }

  private static String nullToEmpty(String v) {
    return v == null ? "" : v.trim();
  }
}
