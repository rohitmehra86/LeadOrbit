package com.leadorbit.security;

import com.leadorbit.store.RecoveryCodeStore;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class RecoveryCodeService {

  private static final char[] ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();
  private static final int CODE_COUNT = 8;

  private final RecoveryCodeStore store;
  private final PasswordEncoder encoder;
  private final SecureRandom random = new SecureRandom();

  public RecoveryCodeService(RecoveryCodeStore store, PasswordEncoder encoder) {
    this.store = store;
    this.encoder = encoder;
  }

  public List<String> rotate(String userId) {
    List<String> plain = new ArrayList<>();
    List<String> hashes = new ArrayList<>();
    for (int i = 0; i < CODE_COUNT; i++) {
      String code = nextCode();
      plain.add(code);
      hashes.add(encoder.encode(normalize(code)));
    }
    store.replaceAll(userId, hashes);
    return plain;
  }

  public boolean consume(String userId, String raw) {
    String code = normalize(raw);
    if (code.length() < 8) {
      return false;
    }
    for (RecoveryCodeStore.CodeRow row : store.unused(userId)) {
      if (encoder.matches(code, row.hash()) && store.markUsed(row.id())) {
        return true;
      }
    }
    return false;
  }

  public int remaining(String userId) {
    return store.unusedCount(userId);
  }

  public void clear(String userId) {
    store.deleteAll(userId);
  }

  static String normalize(String raw) {
    if (raw == null) {
      return "";
    }
    return raw.replace("-", "").replace(" ", "").trim().toUpperCase(Locale.ROOT);
  }

  private String nextCode() {
    char[] buf = new char[10];
    for (int i = 0; i < buf.length; i++) {
      buf[i] = ALPHABET[random.nextInt(ALPHABET.length)];
    }
    return new String(buf, 0, 5) + "-" + new String(buf, 5, 5);
  }
}
