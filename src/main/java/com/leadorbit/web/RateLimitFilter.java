package com.leadorbit.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Simple in-memory rate limit for public lead capture endpoints. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class RateLimitFilter extends OncePerRequestFilter {

  private static final int LIMIT = 30;
  private static final long WINDOW_MS = 60_000L;

  private record Window(AtomicInteger count, long resetAt) {}

  private final Map<String, Window> buckets = new ConcurrentHashMap<>();

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    String path = request.getRequestURI();
    return path == null || !path.startsWith("/api/v1/public/");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String key = request.getRemoteAddr() + "|" + request.getRequestURI();
    long now = Instant.now().toEpochMilli();
    Window window =
        buckets.compute(
            key,
            (k, existing) -> {
              if (existing == null || existing.resetAt() <= now) {
                return new Window(new AtomicInteger(0), now + WINDOW_MS);
              }
              return existing;
            });
    if (window.count().incrementAndGet() > LIMIT) {
      response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
      response.setContentType("application/problem+json");
      response
          .getWriter()
          .write(
              "{\"title\":\"Too Many Requests\",\"status\":429,\"detail\":\"Rate limit exceeded for public lead capture\"}");
      return;
    }
    filterChain.doFilter(request, response);
  }
}
