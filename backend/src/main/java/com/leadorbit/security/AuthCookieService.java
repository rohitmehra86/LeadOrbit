package com.leadorbit.security;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * Manages the HttpOnly session cookie ({@code lo_session}) alongside Bearer headers so browser
 * sessions survive direct URL navigation and reloads without relying solely on JS-readable storage.
 */
@Component
public class AuthCookieService {

  public static final String SESSION_COOKIE_NAME = "lo_session";

  private final long defaultTtlSeconds;

  public AuthCookieService(@Value("${leadorbit.jwt.ttl-seconds:86400}") long defaultTtlSeconds) {
    this.defaultTtlSeconds = defaultTtlSeconds > 0 ? defaultTtlSeconds : 86400L;
  }

  public void setSessionCookie(
      HttpServletRequest request, HttpServletResponse response, String token) {
    setSessionCookie(request, response, token, defaultTtlSeconds);
  }

  public void setSessionCookie(
      HttpServletRequest request, HttpServletResponse response, String token, long ttlSeconds) {
    if (response == null || token == null || token.isBlank()) {
      return;
    }
    ResponseCookie cookie =
        ResponseCookie.from(SESSION_COOKIE_NAME, token.trim())
            .httpOnly(true)
            .secure(isSecureRequest(request))
            .path("/")
            .sameSite("Lax")
            .maxAge(ttlSeconds > 0 ? ttlSeconds : defaultTtlSeconds)
            .build();
    response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
  }

  public void clearSessionCookie(HttpServletRequest request, HttpServletResponse response) {
    if (response == null) {
      return;
    }
    ResponseCookie cookie =
        ResponseCookie.from(SESSION_COOKIE_NAME, "")
            .httpOnly(true)
            .secure(isSecureRequest(request))
            .path("/")
            .sameSite("Lax")
            .maxAge(0)
            .build();
    response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
  }

  /** Extracts Bearer token first, falling back to the {@code lo_session} HttpOnly cookie. */
  public String extractToken(HttpServletRequest request) {
    if (request == null) {
      return null;
    }
    String header = request.getHeader(HttpHeaders.AUTHORIZATION);
    if (header != null && header.startsWith("Bearer ")) {
      String bearer = header.substring(7).trim();
      if (!bearer.isBlank()) {
        return bearer;
      }
    }
    Cookie[] cookies = request.getCookies();
    if (cookies != null) {
      for (Cookie cookie : cookies) {
        if (SESSION_COOKIE_NAME.equals(cookie.getName())) {
          String value = cookie.getValue();
          if (value != null && !value.isBlank()) {
            return value.trim();
          }
        }
      }
    }
    return null;
  }

  public static boolean isSecureRequest(HttpServletRequest request) {
    if (request == null) {
      return false;
    }
    if (request.isSecure()) {
      return true;
    }
    String forwardedProto = request.getHeader("X-Forwarded-Proto");
    if (forwardedProto != null && !forwardedProto.isBlank()) {
      String first = forwardedProto.split(",")[0].trim();
      return "https".equalsIgnoreCase(first);
    }
    return false;
  }
}
