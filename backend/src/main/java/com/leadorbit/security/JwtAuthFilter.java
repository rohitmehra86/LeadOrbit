package com.leadorbit.security;

import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class JwtAuthFilter extends OncePerRequestFilter {

  private final JwtService jwt;
  private final SupabaseIdentityService supabaseIdentity;

  public JwtAuthFilter(JwtService jwt, SupabaseIdentityService supabaseIdentity) {
    this.jwt = jwt;
    this.supabaseIdentity = supabaseIdentity;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String header = request.getHeader(HttpHeaders.AUTHORIZATION);
    if (header != null && header.startsWith("Bearer ")) {
      String token = header.substring(7).trim();
      try {
        Claims claims = jwt.parse(token);
        if (!jwt.isSessionActive(claims)) {
          SecurityContextHolder.clearContext();
        } else {
          UserPrincipal principal =
              new UserPrincipal(
                  claims.getSubject(),
                  String.valueOf(claims.get("email")),
                  String.valueOf(claims.get("fullName")));
          var auth =
              new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
          SecurityContextHolder.getContext().setAuthentication(auth);
        }
      } catch (Exception ignored) {
        SecurityContextHolder.clearContext();
        supabaseIdentity
            .principalForAccessToken(token)
            .ifPresent(
                principal -> {
                  var auth =
                      new UsernamePasswordAuthenticationToken(
                          principal, null, principal.getAuthorities());
                  SecurityContextHolder.getContext().setAuthentication(auth);
                });
      }
    }
    filterChain.doFilter(request, response);
  }
}
