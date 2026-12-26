package com.leadorbit.security;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

  private final JwtAuthFilter jwtAuthFilter;
  private final CrossSiteWriteProtectionFilter crossSiteWriteProtectionFilter;

  @Value("${leadorbit.cors.allowed-origins:http://127.0.0.1:34127,http://localhost:34127}")
  private String allowedOrigins;

  @Value("${leadorbit.cors.allowed-origin-patterns:https://*.vercel.app,http://127.0.0.1:*,http://localhost:*}")
  private String allowedOriginPatterns;

  @Value("${leadorbit.api-auth-required:false}")
  private boolean apiAuthRequired;

  public SecurityConfig(
      JwtAuthFilter jwtAuthFilter,
      CrossSiteWriteProtectionFilter crossSiteWriteProtectionFilter) {
    this.jwtAuthFilter = jwtAuthFilter;
    this.crossSiteWriteProtectionFilter = crossSiteWriteProtectionFilter;
  }

  @Bean
  SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
    http.csrf(csrf -> csrf.disable())
        .cors(Customizer.withDefaults())
        .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .exceptionHandling(
            ex ->
                ex.authenticationEntryPoint(
                        (request, response, authException) -> {
                          response.setStatus(401);
                          response.setContentType("application/problem+json");
                          response
                              .getWriter()
                              .write(
                                  "{\"title\":\"Unauthorized\",\"status\":401,\"detail\":\"Authentication required\"}");
                        })
                    .accessDeniedHandler(
                        (request, response, accessDeniedException) -> {
                          response.setStatus(403);
                          response.setContentType("application/problem+json");
                          response
                              .getWriter()
                              .write(
                                  "{\"title\":\"Forbidden\",\"status\":403,\"detail\":\"Access denied\"}");
                        }))
        .authorizeHttpRequests(
            auth -> {
              auth.requestMatchers(
                      "/livez",
                      "/healthz",
                      "/readyz",
                      "/actuator/health",
                      "/actuator/info",
                      "/api/v1/health",
                      "/api/v1/auth/**",
                      "/api/v1/billing/plans",
                      "/api/v1/billing/webhooks/**",
                      "/api/v1/webhooks/heygen",
                      "/api/v1/meta/oauth/callback",
                      "/api/v1/meta/facebook/**",
                      "/api/v1/meta/webhooks/**",
                      "/api/v1/meta/creative-templates",
                      "/api/v1/public/**",
                      "/privacy",
                      "/privacy-policy",
                      "/terms",
                      "/terms-of-service",
                      "/css/**",
                      "/images/**",
                      "/error")
                  .permitAll()
                  // Meta OAuth return (?step=pick&nonce=) loads assets before JWT hydrate.
                  // Controller still requires a valid pending nonce (or membership).
                  .requestMatchers(
                      HttpMethod.GET,
                      "/api/v1/orgs/*/meta/oauth/assets",
                      "/api/v1/orgs/*/meta/assets")
                  .permitAll()
                  .requestMatchers(HttpMethod.OPTIONS, "/**")
                  .permitAll()
                  .requestMatchers("/app/**", "/", "/p/**", "/h2/**")
                  .permitAll();
              if (apiAuthRequired) {
                auth.requestMatchers("/api/**").authenticated();
              } else {
                // Legacy Thymeleaf UI calls org APIs without JWT during cutover.
                auth.requestMatchers("/api/**").permitAll();
              }
              auth.anyRequest().permitAll();
            })
        .headers(h -> h.frameOptions(f -> f.disable()).cacheControl(c -> c.disable()))
        .addFilterBefore(crossSiteWriteProtectionFilter, UsernamePasswordAuthenticationFilter.class)
        .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);
    return http.build();
  }

  @Bean
  CorsConfigurationSource corsConfigurationSource() {
    CorsConfiguration config = new CorsConfiguration();
    // Use origin patterns only (Spring forbids mixing with setAllowedOrigins).
    java.util.LinkedHashSet<String> patterns = new java.util.LinkedHashSet<>();
    java.util.Arrays.stream(allowedOrigins.split(","))
        .map(String::trim)
        .filter(s -> !s.isEmpty())
        .forEach(patterns::add);
    java.util.Arrays.stream(allowedOriginPatterns.split(","))
        .map(String::trim)
        .filter(s -> !s.isEmpty())
        .forEach(patterns::add);
    config.setAllowedOriginPatterns(List.copyOf(patterns));
    config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
    config.setAllowedHeaders(List.of("*"));
    config.setAllowCredentials(true);
    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/**", config);
    return source;
  }
}
