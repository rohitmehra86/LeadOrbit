package com.leadorbit.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * In-memory rate limits for public lead capture and sensitive AI/credential/media write paths.
 * Per-instance only — pair with edge limits in production.
 *
 * <p>GET job-status polls ({@code /creative-studio/.../jobs/{id}}) are intentionally excluded so
 * Studio polling is not failed by this filter. Edge (Cloudflare) challenges on those paths must be
 * handled with backoff in the UI / a narrow Cloudflare Skip rule — not by failing the AI job.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class RateLimitFilter extends OncePerRequestFilter {

  private record Window(AtomicInteger count, long resetAt) {}

  private final Map<String, Window> buckets = new ConcurrentHashMap<>();

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    String path = request.getRequestURI();
    if (path == null) return true;
    if (path.startsWith("/api/v1/public/")) return false;
    if (isSensitiveAuthPath(path)) {
      return false;
    }
    // Do not rate-limit authenticated job status GETs (Studio polls).
    if (!"POST".equalsIgnoreCase(request.getMethod())
        && !"PUT".equalsIgnoreCase(request.getMethod())) {
      return true;
    }
    return !(path.contains("/ai/credentials")
        || path.contains("/ai/images")
        || path.contains("/creatives/generate")
        || path.contains("/creative-studio/")
        || path.contains("/media/upload")
        || path.contains("/campaign-wizard/launch")
        || path.contains("/invitations")
        || (path.startsWith("/api/v1/orgs/") && path.endsWith("/members")));
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String path = request.getRequestURI();
    boolean pub = path != null && path.startsWith("/api/v1/public/");
    boolean auth = path != null && path.startsWith("/api/v1/auth/");
    boolean inviteWrite =
        path != null
            && (path.contains("/invitations")
                || (path.startsWith("/api/v1/orgs/") && path.endsWith("/members")));
    int limit = auth ? 12 : inviteWrite ? 20 : pub ? 30 : 60;
    long windowMs = 60_000L;
    String key = clientKey(request) + "|" + (pub ? path : bucketGroup(path));
    long now = Instant.now().toEpochMilli();
    if (buckets.size() > 5_000) {
      buckets.entrySet().removeIf(entry -> entry.getValue().resetAt() <= now);
    }
    Window window =
        buckets.compute(
            key,
            (k, existing) -> {
              if (existing == null || existing.resetAt() <= now) {
                return new Window(new AtomicInteger(0), now + windowMs);
              }
              return existing;
            });
    if (window.count().incrementAndGet() > limit) {
      response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
      response.setContentType("application/problem+json");
      response
          .getWriter()
          .write(
              "{\"title\":\"Too Many Requests\",\"status\":429,\"detail\":\"Rate limit exceeded\"}");
      return;
    }
    filterChain.doFilter(request, response);
  }

  static boolean isSensitiveAuthPath(String path) {
    return path.startsWith("/api/v1/auth/login")
        || path.startsWith("/api/v1/auth/register")
        || path.startsWith("/api/v1/auth/password/")
        || path.startsWith("/api/v1/auth/mfa/")
        || path.startsWith("/api/v1/auth/email/verify")
        || path.startsWith("/api/v1/auth/supabase/prepare-login")
        || path.startsWith("/api/v1/auth/session")
        || path.startsWith("/api/v1/auth/invite/accept")
        || path.startsWith("/api/v1/auth/google/callback")
        || path.startsWith("/api/v1/auth/google/start");
  }

  static String clientKey(HttpServletRequest request) {
    String remote = request.getRemoteAddr() == null ? "" : request.getRemoteAddr();
    if (isTrustedProxy(remote)) {
      String forwarded = request.getHeader("X-Forwarded-For");
      if (forwarded != null && !forwarded.isBlank()) {
        String first = forwarded.split(",")[0].trim();
        if (!first.isBlank()) {
          return first;
        }
      }
    }
    return remote;
  }

  private static boolean isTrustedProxy(String remote) {
    if (remote == null || remote.isBlank()) {
      return false;
    }
    try {
      InetAddress address = InetAddress.getByName(remote);
      return address.isLoopbackAddress() || address.isSiteLocalAddress() || address.isLinkLocalAddress();
    } catch (Exception e) {
      return false;
    }
  }

  private static String bucketGroup(String path) {
    if (path.contains("/ai/credentials")) return "ai-credentials";
    if (path.contains("/creative-studio/images")) return "ai-images";
    if (path.contains("/creative-studio/") || path.contains("/creatives/generate")) return "ai-gen";
    if (path.contains("/media/upload")) return "media";
    if (path.contains("/campaign-wizard/launch")) return "launch";
    if (path.contains("/invitations")
        || (path.startsWith("/api/v1/orgs/") && path.endsWith("/members"))) return "invitations";
    return path;
  }
}
