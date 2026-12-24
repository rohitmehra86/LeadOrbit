package com.leadorbit.security;

import java.nio.ByteBuffer;
import java.security.SecureRandom;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;

@Service
public class TotpService {

  private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
  private final SecureRandom random = new SecureRandom();

  public String newSecret() {
    byte[] buf = new byte[20];
    random.nextBytes(buf);
    return base32(buf);
  }

  public boolean verify(String secret, String code) {
    if (secret == null || code == null || !code.matches("\\d{6}")) {
      return false;
    }
    long step = System.currentTimeMillis() / 1000 / 30;
    for (int i = -1; i <= 1; i++) {
      if (code.equals(generate(secret, step + i))) {
        return true;
      }
    }
    return false;
  }

  public String otpauthUri(String email, String secret) {
    return "otpauth://totp/LeadOrbit:" + email + "?secret=" + secret + "&issuer=LeadOrbit&digits=6";
  }

  private String generate(String secret, long step) {
    try {
      byte[] key = base32Decode(secret);
      Mac mac = Mac.getInstance("HmacSHA1");
      mac.init(new SecretKeySpec(key, "HmacSHA1"));
      byte[] hmac = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
      int offset = hmac[hmac.length - 1] & 0x0f;
      int binary =
          ((hmac[offset] & 0x7f) << 24)
              | ((hmac[offset + 1] & 0xff) << 16)
              | ((hmac[offset + 2] & 0xff) << 8)
              | (hmac[offset + 3] & 0xff);
      return String.format("%06d", binary % 1_000_000);
    } catch (Exception e) {
      return "";
    }
  }

  private static String base32(byte[] data) {
    StringBuilder out = new StringBuilder();
    int buffer = 0;
    int bits = 0;
    for (byte b : data) {
      buffer = (buffer << 8) | (b & 0xff);
      bits += 8;
      while (bits >= 5) {
        out.append(ALPHABET.charAt((buffer >> (bits - 5)) & 31));
        bits -= 5;
      }
    }
    if (bits > 0) {
      out.append(ALPHABET.charAt((buffer << (5 - bits)) & 31));
    }
    return out.toString();
  }

  private static byte[] base32Decode(String input) {
    String s = input.trim().toUpperCase().replace("=", "");
    int buffer = 0;
    int bits = 0;
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    for (int i = 0; i < s.length(); i++) {
      int val = ALPHABET.indexOf(s.charAt(i));
      if (val < 0) {
        continue;
      }
      buffer = (buffer << 5) | val;
      bits += 5;
      if (bits >= 8) {
        out.write((buffer >> (bits - 8)) & 0xff);
        bits -= 8;
      }
    }
    return out.toByteArray();
  }
}
