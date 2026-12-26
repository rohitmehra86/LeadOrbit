package com.leadorbit.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Server-side Supabase Auth calls. The service role key never leaves this process.
 * User access tokens are verified with the Auth server so both HS256 and asymmetric
 * project signing keys work.
 */
@Component
public class SupabaseAuthClient {

  public record AuthUser(
      String id,
      String email,
      String fullName,
      String organizationName,
      boolean emailConfirmed,
      boolean mfaRequired,
      String aal,
      boolean hasVerifiedFactor) {
    public AuthUser(
        String id,
        String email,
        String fullName,
        String organizationName,
        boolean emailConfirmed,
        boolean mfaRequired,
        String aal) {
      this(id, email, fullName, organizationName, emailConfirmed, mfaRequired, aal, mfaRequired);
    }
  }

  private final String url;
  private final String anonKey;
  private final String serviceRoleKey;
  private final ObjectMapper mapper;
  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
  private volatile boolean googleEnabled;
  private volatile long googleCheckedAt;

  public SupabaseAuthClient(
      @Value("${leadorbit.supabase.url:}") String url,
      @Value("${leadorbit.supabase.anon-key:}") String anonKey,
      @Value("${leadorbit.supabase.service-role-key:}") String serviceRoleKey,
      ObjectMapper mapper) {
    this.url = url == null ? "" : url.replaceAll("/$", "");
    this.anonKey = anonKey == null ? "" : anonKey.trim();
    this.serviceRoleKey = serviceRoleKey == null ? "" : serviceRoleKey.trim();
    this.mapper = mapper;
  }

  public boolean configured() {
    return !url.isBlank() && !anonKey.isBlank();
  }

  public boolean adminConfigured() {
    return configured() && !serviceRoleKey.isBlank();
  }

  public boolean googleEnabled() {
    if (!configured()) {
      return false;
    }
    long now = System.currentTimeMillis();
    if (googleCheckedAt > 0 && now - googleCheckedAt < 60_000L) {
      return googleEnabled;
    }
    boolean enabled = false;
    try {
      HttpResponse<String> response =
          http.send(
              HttpRequest.newBuilder(URI.create(url + "/auth/v1/settings"))
                  .timeout(Duration.ofSeconds(8))
                  .header("apikey", anonKey)
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() == 200) {
        enabled = mapper.readTree(response.body()).path("external").path("google").asBoolean(false);
      }
    } catch (Exception ignored) {
      enabled = false;
    }
    googleEnabled = enabled;
    googleCheckedAt = now;
    return enabled;
  }

  public String url() {
    return url;
  }

  public String anonKey() {
    return anonKey;
  }

  public Optional<AuthUser> userFromAccessToken(String accessToken) {
    if (!configured() || accessToken == null || accessToken.isBlank()) {
      return Optional.empty();
    }
    try {
      HttpResponse<String> response =
          http.send(
              HttpRequest.newBuilder(URI.create(url + "/auth/v1/user"))
                  .timeout(Duration.ofSeconds(10))
                  .header("apikey", anonKey)
                  .header("Authorization", "Bearer " + accessToken)
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() != 200) {
        return Optional.empty();
      }
      JsonNode body = mapper.readTree(response.body());
      String id = body.path("id").asText("");
      String email = body.path("email").asText("").toLowerCase();
      if (id.isBlank() || email.isBlank()) {
        return Optional.empty();
      }
      String name = body.path("user_metadata").path("full_name").asText("");
      if (name.isBlank()) {
        name = body.path("user_metadata").path("name").asText(email);
      }
      String organizationName = body.path("user_metadata").path("organization_name").asText("");
      boolean confirmed = !body.path("email_confirmed_at").asText("").isBlank();
      String aal = jwtClaim(accessToken, "aal");
      boolean verifiedFactor = false;
      for (JsonNode factor : body.path("factors")) {
        if ("verified".equals(factor.path("status").asText())) {
          verifiedFactor = true;
          break;
        }
      }
      boolean mfaRequired = verifiedFactor && !"aal2".equals(aal);
      return Optional.of(
          new AuthUser(
              id, email, name, organizationName, confirmed, mfaRequired, aal, verifiedFactor));
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  public Optional<String> createConfirmedUser(String email, String password, String fullName) {
    return adminUser(
        Map.of(
            "email", email.toLowerCase(),
            "password", password,
            "email_confirm", true,
            "user_metadata", Map.of("full_name", fullName == null ? email : fullName)));
  }

  public Optional<String> importUserWithPasswordHash(
      String email, String passwordHash, String fullName) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("email", email.toLowerCase());
    body.put("password_hash", passwordHash);
    body.put("email_confirm", true);
    body.put("user_metadata", Map.of("full_name", fullName == null ? email : fullName));
    return adminUser(body);
  }

  public Optional<String> findUserIdByEmail(String email) {
    if (!adminConfigured()) {
      return Optional.empty();
    }
    try {
      HttpResponse<String> response =
          http.send(
              HttpRequest.newBuilder(
                      URI.create(
                          url
                              + "/auth/v1/admin/users?email="
                              + java.net.URLEncoder.encode(
                                  email.toLowerCase(), java.nio.charset.StandardCharsets.UTF_8)))
                  .timeout(Duration.ofSeconds(12))
                  .header("apikey", serviceRoleKey)
                  .header("Authorization", "Bearer " + serviceRoleKey)
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() != 200) {
        return Optional.empty();
      }
      JsonNode body = mapper.readTree(response.body());
      JsonNode users = body.path("users");
      if (users.isArray()) {
        for (JsonNode user : users) {
          if (email.equalsIgnoreCase(user.path("email").asText())) {
            String id = user.path("id").asText("");
            if (!id.isBlank()) {
              return Optional.of(id);
            }
          }
        }
      }
      return Optional.empty();
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  public boolean verifyPassword(String email, String password) {
    if (!configured() || email == null || password == null) {
      return false;
    }
    try {
      HttpResponse<String> response =
          http.send(
              HttpRequest.newBuilder(URI.create(url + "/auth/v1/token?grant_type=password"))
                  .timeout(Duration.ofSeconds(12))
                  .header("apikey", anonKey)
                  .header("Content-Type", "application/json")
                  .POST(
                      HttpRequest.BodyPublishers.ofString(
                          mapper.writeValueAsString(
                              Map.of("email", email.toLowerCase(), "password", password))))
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      return response.statusCode() == 200;
    } catch (Exception e) {
      return false;
    }
  }

  public boolean updatePasswordWithAccessToken(String accessToken, String password) {
    if (!configured() || accessToken == null || accessToken.isBlank() || password == null) {
      return false;
    }
    try {
      HttpResponse<String> response =
          http.send(
              HttpRequest.newBuilder(URI.create(url + "/auth/v1/user"))
                  .timeout(Duration.ofSeconds(12))
                  .header("apikey", anonKey)
                  .header("Authorization", "Bearer " + accessToken)
                  .header("Content-Type", "application/json")
                  .PUT(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(Map.of("password", password))))
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      return response.statusCode() < 300;
    } catch (Exception e) {
      return false;
    }
  }

  public void logoutOtherSessions(String accessToken) {
    logoutAccessToken(accessToken, "others");
  }

  public boolean unenrollAllFactors(String authUserId) {
    if (!adminConfigured() || authUserId == null || authUserId.isBlank()) {
      return false;
    }
    try {
      HttpResponse<String> listed =
          http.send(
              HttpRequest.newBuilder(URI.create(url + "/auth/v1/admin/users/" + authUserId + "/factors"))
                  .timeout(Duration.ofSeconds(12))
                  .header("apikey", serviceRoleKey)
                  .header("Authorization", "Bearer " + serviceRoleKey)
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      if (listed.statusCode() >= 300) {
        return false;
      }
      JsonNode body = mapper.readTree(listed.body());
      JsonNode factors = body.isArray() ? body : body.path("factors");
      if (!factors.isArray()) {
        return true;
      }
      boolean ok = true;
      for (JsonNode factor : factors) {
        String factorId = factor.path("id").asText("");
        if (factorId.isBlank()) {
          continue;
        }
        HttpResponse<String> deleted =
            http.send(
                HttpRequest.newBuilder(
                        URI.create(url + "/auth/v1/admin/users/" + authUserId + "/factors/" + factorId))
                    .timeout(Duration.ofSeconds(12))
                    .header("apikey", serviceRoleKey)
                    .header("Authorization", "Bearer " + serviceRoleKey)
                    .DELETE()
                    .build(),
                HttpResponse.BodyHandlers.ofString());
        ok = ok && deleted.statusCode() < 300;
      }
      return ok;
    } catch (Exception e) {
      return false;
    }
  }

  public boolean updateUserPassword(String authUserId, String password) {
    if (!adminConfigured() || authUserId == null || authUserId.isBlank() || password == null) {
      return false;
    }
    try {
      HttpResponse<String> response =
          http.send(
              HttpRequest.newBuilder(URI.create(url + "/auth/v1/admin/users/" + authUserId))
                  .timeout(Duration.ofSeconds(12))
                  .header("apikey", serviceRoleKey)
                  .header("Authorization", "Bearer " + serviceRoleKey)
                  .header("Content-Type", "application/json")
                  .PUT(
                      HttpRequest.BodyPublishers.ofString(
                          mapper.writeValueAsString(Map.of("password", password, "email_confirm", true))))
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      return response.statusCode() < 300;
    } catch (Exception e) {
      return false;
    }
  }

  public void logoutAccessToken(String accessToken, boolean global) {
    logoutAccessToken(accessToken, global ? "global" : "local");
  }

  public void logoutAccessToken(String accessToken, String scope) {
    if (!configured() || accessToken == null || accessToken.isBlank()) {
      return;
    }
    try {
      if (scope == null || scope.isBlank()) {
        scope = "local";
      }
      http.send(
          HttpRequest.newBuilder(URI.create(url + "/auth/v1/logout?scope=" + scope))
              .timeout(Duration.ofSeconds(10))
              .header("apikey", anonKey)
              .header("Authorization", "Bearer " + accessToken)
              .POST(HttpRequest.BodyPublishers.noBody())
              .build(),
          HttpResponse.BodyHandlers.ofString());
    } catch (Exception ignored) {
      // Logout is best-effort. The browser also clears the local session.
    }
  }

  public void logoutAllSessions(String authUserId) {
    if (!adminConfigured() || authUserId == null || authUserId.isBlank()) {
      return;
    }
    try {
      http.send(
          HttpRequest.newBuilder(URI.create(url + "/auth/v1/admin/users/" + authUserId + "/logout"))
              .timeout(Duration.ofSeconds(10))
              .header("apikey", serviceRoleKey)
              .header("Authorization", "Bearer " + serviceRoleKey)
              .POST(HttpRequest.BodyPublishers.noBody())
              .build(),
          HttpResponse.BodyHandlers.ofString());
    } catch (Exception ignored) {
    }
  }

  private Optional<String> adminUser(Map<String, Object> body) {
    if (!adminConfigured()) {
      return Optional.empty();
    }
    try {
      HttpResponse<String> response =
          http.send(
              HttpRequest.newBuilder(URI.create(url + "/auth/v1/admin/users"))
                  .timeout(Duration.ofSeconds(15))
                  .header("apikey", serviceRoleKey)
                  .header("Authorization", "Bearer " + serviceRoleKey)
                  .header("Content-Type", "application/json")
                  .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() >= 300) {
        return Optional.empty();
      }
      String id = mapper.readTree(response.body()).path("id").asText("");
      return id.isBlank() ? Optional.empty() : Optional.of(id);
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  private String jwtClaim(String jwt, String claim) {
    try {
      String[] parts = jwt.split("\\.");
      if (parts.length < 2) {
        return "";
      }
      byte[] decoded = java.util.Base64.getUrlDecoder().decode(parts[1]);
      return mapper.readTree(decoded).path(claim).asText("");
    } catch (Exception e) {
      return "";
    }
  }
}
