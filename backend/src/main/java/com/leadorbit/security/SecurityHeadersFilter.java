package com.leadorbit.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Applies defensive HTTP security headers on every backend response and strict no-store caching on
 * auth and organization-scoped API endpoints.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 5)
public class SecurityHeadersFilter extends OncePerRequestFilter {

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String path = request.getRequestURI() == null ? "" : request.getRequestURI();

    response.setHeader("X-Content-Type-Options", "nosniff");
    response.setHeader("X-Frame-Options", path.startsWith("/h2") ? "SAMEORIGIN" : "DENY");
    response.setHeader("Referrer-Policy", "strict-origin-when-cross-origin");
    response.setHeader("Permissions-Policy", "camera=(), microphone=(), geolocation=(), payment=()");

    if (AuthCookieService.isSecureRequest(request)) {
      response.setHeader("Strict-Transport-Security", "max-age=31536000; includeSubDomains");
    }

    if (path.startsWith("/api/v1/auth/") || path.startsWith("/api/v1/orgs/")) {
      response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store, no-cache, must-revalidate, max-age=0");
      response.setHeader(HttpHeaders.PRAGMA, "no-cache");
    }

    filterChain.doFilter(request, response);
  }
}
