package com.leadorbit.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Fetch-Metadata CSRF / cross-site write protection.
 *
 * <p>Refuses state-changing API requests that send {@code Sec-Fetch-Site} with any value other than
 * {@code same-origin} or {@code none}. Requests that omit {@code Sec-Fetch-Site} (API clients,
 * webhooks, server-to-server) and external webhook/public capture endpoints remain unaffected, and
 * {@code Origin}/{@code Host} are never compared so reverse-proxied deployments (Render) stay safe.
 */
@Component
public class CrossSiteWriteProtectionFilter extends OncePerRequestFilter {

  private static final Set<String> STATE_CHANGING_METHODS =
      Set.of("POST", "PUT", "PATCH", "DELETE");

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    String method = request.getMethod();
    if (method == null || !STATE_CHANGING_METHODS.contains(method.toUpperCase())) {
      return true;
    }
    String path = request.getRequestURI();
    if (path == null || !path.startsWith("/api/")) {
      return true;
    }
    return path.startsWith("/api/v1/billing/webhooks/")
        || path.startsWith("/api/v1/webhooks/")
        || path.startsWith("/api/v1/meta/webhooks/")
        || path.startsWith("/api/v1/meta/facebook/")
        || path.startsWith("/api/v1/public/");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String fetchSite = request.getHeader("Sec-Fetch-Site");
    if (fetchSite != null && !fetchSite.isBlank()) {
      String normalized = fetchSite.trim().toLowerCase();
      if (!"same-origin".equals(normalized) && !"none".equals(normalized)) {
        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType("application/problem+json");
        response
            .getWriter()
            .write(
                "{\"title\":\"Forbidden\",\"status\":403,\"detail\":\"Cross-site state-changing requests are not permitted\"}");
        return;
      }
    }
    filterChain.doFilter(request, response);
  }
}
