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
 * AES-GCM encryption for secrets at rest (Meta tokens, OAuth pending). Values are stored as
 * {@code enc:v1:<base64(iv|ciphertext|tag)>}. Plaintext legacy rows are still readable.
 */
@Component
public class TokenCrypto {

  public static final String PREFIX = "enc:v1:";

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

  public String encrypt(String plaintext) {
    if (plaintext == null || plaintext.isBlank()) {
      return plaintext;
    }
    if (plaintext.startsWith(PREFIX)) {
      return plaintext;
    }
    try {
      byte[] iv = new byte[12];
      random.nextBytes(iv);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
      byte[] cipherText = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
      ByteBuffer buf = ByteBuffer.allocate(iv.length + cipherText.length);
      buf.put(iv);
      buf.put(cipherText);
      return PREFIX + Base64.getEncoder().encodeToString(buf.array());
    } catch (Exception e) {
      throw new IllegalStateException("Token encryption failed", e);
    }
  }

  public String decrypt(String stored) {
    if (stored == null || stored.isBlank()) {
      return stored;
    }
    if (!stored.startsWith(PREFIX)) {
      return stored; // legacy plaintext
    }
    try {
      byte[] all = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
      byte[] iv = new byte[12];
      byte[] cipherText = new byte[all.length - 12];
      System.arraycopy(all, 0, iv, 0, 12);
      System.arraycopy(all, 12, cipherText, 0, cipherText.length);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
      return new String(cipher.doFinal(cipherText), StandardCharsets.UTF_8);
    } catch (Exception e) {
      throw new IllegalStateException("Token decryption failed", e);
    }
  }
}
