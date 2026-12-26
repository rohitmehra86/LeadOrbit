package com.leadorbit.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class JwtService {

  private final SecretKey key;
  private final long ttlSeconds;
  private final SessionStore sessions;

  public JwtService(
      @Value("${leadorbit.jwt.secret:leadorbit-dev-secret-change-me-32chars!!}") String secret,
      @Value("${leadorbit.jwt.ttl-seconds:86400}") long ttlSeconds,
      SessionStore sessions) {
    byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
    if (bytes.length < 32) {
      byte[] padded = new byte[32];
      System.arraycopy(bytes, 0, padded, 0, bytes.length);
      bytes = padded;
    }
    this.key = Keys.hmacShaKeyFor(bytes);
    this.ttlSeconds = ttlSeconds;
    this.sessions = sessions;
  }

  public String issue(String userId, String email, String fullName) {
    Instant now = Instant.now();
    Instant exp = now.plusSeconds(ttlSeconds);
    String jti = SessionStore.newJti();
    sessions.record(jti, userId, exp);
    return Jwts.builder()
        .id(jti)
        .subject(userId)
        .claims(Map.of("email", email, "fullName", fullName))
        .issuedAt(Date.from(now))
        .expiration(Date.from(exp))
        .signWith(key)
        .compact();
  }

  public Claims parse(String token) {
    return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
  }

  public boolean isSessionActive(Claims claims) {
    String jti = claims.getId();
    if (jti == null || jti.isBlank()) {
      return true; // legacy tokens without jti
    }
    return sessions.isActive(jti);
  }

  public void revoke(Claims claims) {
    if (claims.getId() != null) {
      sessions.revoke(claims.getId());
    }
  }

  public void revokeAll(String userId) {
    sessions.revokeAllForUser(userId);
  }

  public void revokeOthers(String userId, String keepJti) {
    sessions.revokeOthersForUser(userId, keepJti);
  }
}
