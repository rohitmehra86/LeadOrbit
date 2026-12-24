package com.leadorbit.web;

import com.leadorbit.email.EmailService;
import com.leadorbit.security.JwtService;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.security.RbacBootstrap;
import com.leadorbit.security.TokenCrypto;
import com.leadorbit.security.TotpService;
import com.leadorbit.security.UserPrincipal;
import com.leadorbit.store.AuthTokenStore;
import com.leadorbit.store.BillingStore;
import com.leadorbit.store.MfaChallengeStore;
import com.leadorbit.store.UserStore;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Validated
public class AuthController {

  public record RegisterRequest(
      @Email @NotBlank String email,
      @NotBlank @Size(min = 8, max = 128) String password,
      @NotBlank @Size(min = 2, max = 120) String fullName,
      @NotBlank @Size(min = 2, max = 120) String organizationName) {}

  public record LoginRequest(@Email @NotBlank String email, @NotBlank String password) {}

  public record EmailRequest(@Email @NotBlank String email) {}

  public record ResetPasswordRequest(
      @NotBlank String token, @NotBlank @Size(min = 8, max = 128) String password) {}

  public record VerifyEmailRequest(@NotBlank String token) {}

  public record AcceptInviteRequest(
      @NotBlank String token,
      @NotBlank @Size(min = 8, max = 128) String password,
      @NotBlank @Size(min = 2, max = 120) String fullName) {}

  public record MfaVerifyRequest(@NotBlank String challengeId, @NotBlank String code) {}

  public record MfaCodeRequest(@NotBlank String code) {}

  private final UserStore users;
  private final PasswordEncoder encoder;
  private final JwtService jwt;
  private final OrgAccessService access;
  private final AuthTokenStore tokens;
  private final BillingStore billing;
  private final EmailService email;
  private final RbacBootstrap rbac;
  private final TotpService totp;
  private final TokenCrypto crypto;
  private final MfaChallengeStore mfaChallenges;
  private final com.leadorbit.security.SupabaseAuthClient supabaseAuth;
  private final com.leadorbit.security.SupabaseIdentityService supabaseIdentity;
  private final String frontendUrl;
  private final String googleClientId;
  private final String googleClientSecret;
  private final String googleRedirectUri;

  public AuthController(
      UserStore users,
      PasswordEncoder encoder,
      JwtService jwt,
      OrgAccessService access,
      AuthTokenStore tokens,
      BillingStore billing,
      EmailService email,
      RbacBootstrap rbac,
      TotpService totp,
      TokenCrypto crypto,
      MfaChallengeStore mfaChallenges,
      com.leadorbit.security.SupabaseAuthClient supabaseAuth,
      com.leadorbit.security.SupabaseIdentityService supabaseIdentity,
      @Value("${leadorbit.frontend-url:http://127.0.0.1:34127}") String frontendUrl,
      @Value("${leadorbit.google.client-id:}") String googleClientId,
      @Value("${leadorbit.google.client-secret:}") String googleClientSecret,
      @Value("${leadorbit.google.redirect-uri:}") String googleRedirectUri) {
    this.users = users;
    this.encoder = encoder;
    this.jwt = jwt;
    this.access = access;
    this.tokens = tokens;
    this.billing = billing;
    this.email = email;
    this.rbac = rbac;
    this.totp = totp;
    this.crypto = crypto;
    this.mfaChallenges = mfaChallenges;
    this.supabaseAuth = supabaseAuth;
    this.supabaseIdentity = supabaseIdentity;
    this.frontendUrl =
        frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
    this.googleClientId = googleClientId;
    this.googleClientSecret = googleClientSecret;
    this.googleRedirectUri = googleRedirectUri;
  }

  public record SessionLinkRequest(String fullName, String organizationName) {}

  public record PrepareLoginRequest(@Email @NotBlank String email, @NotBlank String password) {}

  @PostMapping("/api/v1/auth/register")
  public Map<String, Object> register(@RequestBody RegisterRequest body) {
    if (supabaseAuth.configured()) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "Create the account with Supabase Auth");
    }
    if (users.findByEmail(body.email()).isPresent()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Email already registered");
    }
    var user = users.create(body.email(), encoder.encode(body.password()), body.fullName());
    String orgId = users.createOrg(body.organizationName());
    users.addMember(orgId, user.id(), "owner");
    rbac.onOrgCreated(orgId, user.id());
    billing.ensureTrial(orgId);

    Map<String, Object> emailVerification = new LinkedHashMap<>();
    emailVerification.put("required", true);
    emailVerification.put("emailConfigured", email.configured());
    try {
      String verifyRaw =
          tokens.issue(
              user.id(),
              "email_verify",
              Instant.now().plus(2, ChronoUnit.DAYS),
              orgId,
              "owner",
              user.email());
      String verifyUrl = frontendUrl + "/verify-email?token=" + verifyRaw;
      emailVerification.put("verifyUrl", verifyUrl);
      var send = email.sendVerifyEmail(user.email(), verifyUrl);
      emailVerification.put("delivered", send.sent());
      emailVerification.put("provider", send.provider());
      if (!send.sent()) {
        emailVerification.put("deliveryError", send.error());
        emailVerification.put(
            "note",
            "Email not delivered — use verifyUrl in development or configure RESEND_API_KEY");
      }
    } catch (Exception e) {
      emailVerification.put("issued", false);
      emailVerification.put("error", "auth token table unavailable");
    }

    users.audit(orgId, user.id(), "auth.register", "Created org " + body.organizationName());
    String token = jwt.issue(user.id(), user.email(), user.fullName());
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("token", token);
    out.put(
        "user",
        Map.of("id", user.id(), "email", user.email(), "fullName", user.fullName()));
    out.put("organizations", users.listMemberships(user.id()));
    out.put("emailVerification", emailVerification);
    return out;
  }

  @PostMapping("/api/v1/auth/login")
  public Map<String, Object> login(@RequestBody LoginRequest body) {
    if (supabaseAuth.configured()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sign in with Supabase Auth");
    }
    var user =
        users
            .findByEmail(body.email())
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials"));
    if (!encoder.matches(body.password(), user.passwordHash())) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
    }
    if (users.isDeactivated(user.id())) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is deactivated");
    }
    var security = users.security(user.id());
    if (security.mfaEnabled()) {
      String challenge = mfaChallenges.issue(user.id(), Instant.now().plus(5, ChronoUnit.MINUTES));
      Map<String, Object> pending = new LinkedHashMap<>();
      pending.put("mfaRequired", true);
      pending.put("challengeId", challenge);
      return pending;
    }
    return issueSession(user);
  }

  @PostMapping("/api/v1/auth/mfa/verify")
  public Map<String, Object> verifyMfa(@RequestBody MfaVerifyRequest body) {
    String userId =
        mfaChallenges
            .consume(body.challengeId())
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid MFA challenge"));
    var user =
        users
            .findById(userId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid MFA challenge"));
    var security = users.security(userId);
    String secret = security.mfaSecretEnc() == null ? "" : crypto.decrypt(security.mfaSecretEnc());
    if (!totp.verify(secret, body.code())) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid verification code");
    }
    users.audit(null, userId, "auth.mfa_verified", "login");
    return issueSession(user);
  }

  @GetMapping("/api/v1/auth/providers")
  public Map<String, Object> providers() {
    Map<String, Object> out = new LinkedHashMap<>();
    boolean supabase = supabaseAuth.configured();
    out.put("supabase", supabase);
    out.put(
        "google",
        supabase
            || (googleClientId != null
                && !googleClientId.isBlank()
                && googleClientSecret != null
                && !googleClientSecret.isBlank()));
    out.put("mfa", true);
    out.put("supabaseAdmin", supabaseAuth.adminConfigured());
    if (supabase) {
      out.put("supabaseUrl", supabaseAuth.url());
      out.put("supabaseAnonKey", supabaseAuth.anonKey());
    }
    return out;
  }

  @PostMapping("/api/v1/auth/supabase/prepare-login")
  public Map<String, Object> prepareLogin(@RequestBody PrepareLoginRequest body) {
    if (!supabaseAuth.configured()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Supabase Auth is not configured");
    }
    supabaseIdentity.prepareExistingLogin(body.email(), body.password());
    return Map.of("ok", true);
  }

  @PostMapping("/api/v1/auth/session")
  public Map<String, Object> linkSession(
      HttpServletRequest request, @RequestBody(required = false) SessionLinkRequest body) {
    if (!supabaseAuth.configured()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Supabase Auth is not configured");
    }
    String header = request.getHeader(HttpHeaders.AUTHORIZATION);
    if (header == null || !header.startsWith("Bearer ")) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
    }
    String accessToken = header.substring(7).trim();
    var authUser =
        supabaseAuth
            .userFromAccessToken(accessToken)
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid session"));
    if (authUser.mfaRequired()) {
      return Map.of("mfaRequired", true);
    }
    if (!authUser.emailConfirmed()) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Confirm your email before signing in");
    }
    String fullName = body == null ? null : body.fullName();
    var user = supabaseIdentity.linkOrCreate(authUser, fullName);
    if (users.isDeactivated(user.id())) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is deactivated");
    }
    String organizationName =
        body != null && body.organizationName() != null && !body.organizationName().isBlank()
            ? body.organizationName().trim()
            : authUser.organizationName();
    if (organizationName != null
        && !organizationName.isBlank()
        && users.listMemberships(user.id()).isEmpty()) {
      String orgId = users.createOrg(organizationName.trim());
      users.addMember(orgId, user.id(), "owner");
      rbac.onOrgCreated(orgId, user.id());
      billing.ensureTrial(orgId);
      users.audit(orgId, user.id(), "auth.register", "Created org " + organizationName.trim());
    }
    users.touchLastLogin(user.id());
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("token", accessToken);
    out.put("user", Map.of("id", user.id(), "email", user.email(), "fullName", user.fullName()));
    out.put("organizations", users.listMemberships(user.id()));
    out.put("emailConfirmed", authUser.emailConfirmed());
    return out;
  }

  @GetMapping("/api/v1/auth/mfa/status")
  public Map<String, Object> mfaStatus() {
    UserPrincipal principal = access.requireUser();
    var security = users.security(principal.id());
    return Map.of("enabled", security.mfaEnabled(), "supabase", supabaseAuth.configured());
  }

  @GetMapping("/api/v1/auth/google/start")
  public Map<String, Object> googleStart() {
    if (googleClientId == null || googleClientId.isBlank()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Google sign-in is not configured");
    }
    String redirect =
        googleRedirectUri == null || googleRedirectUri.isBlank()
            ? frontendUrl + "/auth/callback"
            : googleRedirectUri;
    String url =
        "https://accounts.google.com/o/oauth2/v2/auth?client_id="
            + googleClientId
            + "&redirect_uri="
            + java.net.URLEncoder.encode(redirect, java.nio.charset.StandardCharsets.UTF_8)
            + "&response_type=code&scope=openid%20email%20profile&prompt=select_account";
    return Map.of("url", url);
  }

  @PostMapping("/api/v1/auth/google/callback")
  public Map<String, Object> googleCallback(@RequestBody Map<String, String> body) {
    if (googleClientId == null
        || googleClientId.isBlank()
        || googleClientSecret == null
        || googleClientSecret.isBlank()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Google sign-in is not configured");
    }
    String code = body.getOrDefault("code", "");
    if (code.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing authorization code");
    }
    try {
      String redirect =
          googleRedirectUri == null || googleRedirectUri.isBlank()
              ? frontendUrl + "/auth/callback"
              : googleRedirectUri;
      var client = java.net.http.HttpClient.newHttpClient();
      String form =
          "code="
              + java.net.URLEncoder.encode(code, java.nio.charset.StandardCharsets.UTF_8)
              + "&client_id="
              + java.net.URLEncoder.encode(googleClientId, java.nio.charset.StandardCharsets.UTF_8)
              + "&client_secret="
              + java.net.URLEncoder.encode(googleClientSecret, java.nio.charset.StandardCharsets.UTF_8)
              + "&redirect_uri="
              + java.net.URLEncoder.encode(redirect, java.nio.charset.StandardCharsets.UTF_8)
              + "&grant_type=authorization_code";
      var tokenRes =
          client.send(
              java.net.http.HttpRequest.newBuilder(java.net.URI.create("https://oauth2.googleapis.com/token"))
                  .header("Content-Type", "application/x-www-form-urlencoded")
                  .POST(java.net.http.HttpRequest.BodyPublishers.ofString(form))
                  .build(),
              java.net.http.HttpResponse.BodyHandlers.ofString());
      var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
      var tokenJson = mapper.readTree(tokenRes.body());
      String accessToken = tokenJson.path("access_token").asText("");
      if (accessToken.isBlank()) {
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Google sign-in failed");
      }
      var profileRes =
          client.send(
              java.net.http.HttpRequest.newBuilder(
                      java.net.URI.create("https://openidconnect.googleapis.com/v1/userinfo"))
                  .header("Authorization", "Bearer " + accessToken)
                  .GET()
                  .build(),
              java.net.http.HttpResponse.BodyHandlers.ofString());
      var profile = mapper.readTree(profileRes.body());
      String sub = profile.path("sub").asText("");
      String emailAddr = profile.path("email").asText("").toLowerCase();
      String name = profile.path("name").asText(emailAddr);
      if (sub.isBlank() || emailAddr.isBlank()) {
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Google sign-in failed");
      }
      var existing = users.findByGoogleSub(sub).or(() -> users.findByEmail(emailAddr));
      UserStore.User user;
      if (existing.isPresent()) {
        user = existing.get();
        users.bindGoogle(user.id(), sub);
      } else {
        user = users.create(emailAddr, encoder.encode(UUID.randomUUID().toString()), name);
        users.bindGoogle(user.id(), sub);
        users.markEmailVerified(user.id());
        String orgId = users.createOrg(name + " workspace");
        users.addMember(orgId, user.id(), "owner");
        rbac.onOrgCreated(orgId, user.id());
        billing.ensureTrial(orgId);
      }
      if (users.isDeactivated(user.id())) {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is deactivated");
      }
      var security = users.security(user.id());
      if (security.mfaEnabled()) {
        String challenge = mfaChallenges.issue(user.id(), Instant.now().plus(5, ChronoUnit.MINUTES));
        return Map.of("mfaRequired", true, "challengeId", challenge);
      }
      return issueSession(user);
    } catch (ResponseStatusException e) {
      throw e;
    } catch (Exception e) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Google sign-in failed");
    }
  }

  @PostMapping("/api/v1/auth/mfa/enroll")
  public Map<String, Object> enrollMfa() {
    UserPrincipal principal = access.requireUser();
    String secret = totp.newSecret();
    users.saveMfaSecret(principal.id(), crypto.encrypt(secret));
    return Map.of("secret", secret, "otpauthUri", totp.otpauthUri(principal.email(), secret));
  }

  @PostMapping("/api/v1/auth/mfa/confirm")
  public Map<String, Object> confirmMfa(@RequestBody MfaCodeRequest body) {
    UserPrincipal principal = access.requireUser();
    var security = users.security(principal.id());
    String secret = security.mfaSecretEnc() == null ? "" : crypto.decrypt(security.mfaSecretEnc());
    if (!totp.verify(secret, body.code())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid verification code");
    }
    users.enableMfa(principal.id());
    users.audit(null, principal.id(), "auth.mfa_enabled", "totp");
    return Map.of("ok", true);
  }

  @PostMapping("/api/v1/auth/mfa/disable")
  public Map<String, Object> disableMfa(@RequestBody MfaCodeRequest body) {
    UserPrincipal principal = access.requireUser();
    var security = users.security(principal.id());
    String secret = security.mfaSecretEnc() == null ? "" : crypto.decrypt(security.mfaSecretEnc());
    if (!totp.verify(secret, body.code())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid verification code");
    }
    users.disableMfa(principal.id());
    users.audit(null, principal.id(), "auth.mfa_disabled", "totp");
    return Map.of("ok", true);
  }

  @PostMapping("/api/v1/auth/sessions/revoke-all")
  public Map<String, Object> revokeAllSessions(HttpServletRequest request) {
    UserPrincipal principal = access.requireUser();
    jwt.revokeAll(principal.id());
    users.authUserId(principal.id()).ifPresent(supabaseAuth::logoutAllSessions);
    String header = request.getHeader(HttpHeaders.AUTHORIZATION);
    if (header != null && header.startsWith("Bearer ")) {
      supabaseAuth.logoutAccessToken(header.substring(7).trim(), true);
    }
    users.audit(null, principal.id(), "auth.sessions_revoked", "all");
    return Map.of("ok", true);
  }

  private Map<String, Object> issueSession(UserStore.User user) {
    users.touchLastLogin(user.id());
    String token = jwt.issue(user.id(), user.email(), user.fullName());
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("token", token);
    out.put(
        "user",
        Map.of("id", user.id(), "email", user.email(), "fullName", user.fullName()));
    out.put("organizations", users.listMemberships(user.id()));
    users.audit(null, user.id(), "auth.login", "session issued");
    return out;
  }

  @GetMapping("/api/v1/auth/me")
  public Map<String, Object> me() {
    UserPrincipal principal = access.requireUser();
    return Map.of(
        "user",
        Map.of("id", principal.id(), "email", principal.email(), "fullName", principal.fullName()),
        "organizations",
        users.listMemberships(principal.id()));
  }

  @PostMapping("/api/v1/auth/logout")
  public Map<String, Object> logout(HttpServletRequest request) {
    String header = request.getHeader(HttpHeaders.AUTHORIZATION);
    if (header != null && header.startsWith("Bearer ")) {
      String token = header.substring(7).trim();
      try {
        Claims claims = jwt.parse(token);
        jwt.revoke(claims);
      } catch (Exception ignored) {
        supabaseAuth.logoutAccessToken(token, false);
      }
    }
    return Map.of("ok", true);
  }

  @PostMapping("/api/v1/auth/password/forgot")
  public Map<String, Object> forgotPassword(@RequestBody EmailRequest body) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("ok", true);
    out.put("message", "If an account exists, a reset email was attempted");
    out.put("emailConfigured", email.configured());
    var user = users.findByEmail(body.email());
    if (user.isPresent()) {
      try {
        String raw =
            tokens.issue(
                user.get().id(),
                "password_reset",
                Instant.now().plus(1, ChronoUnit.HOURS),
                null,
                null,
                user.get().email());
        String resetUrl = frontendUrl + "/reset-password?token=" + raw;
        var send = email.sendPasswordReset(user.get().email(), resetUrl);
        out.put("delivered", send.sent());
        out.put("provider", send.provider());
        if (!send.sent()) {
          out.put("deliveryError", send.error());
          out.put("resetUrl", resetUrl);
          out.put(
              "note",
              "Email not delivered — configure RESEND_API_KEY or use resetUrl in development");
        }
      } catch (Exception e) {
        out.put("note", "Password reset token storage unavailable on this database");
      }
      users.audit(null, user.get().id(), "auth.password_forgot", user.get().email());
    }
    return out;
  }

  @PostMapping("/api/v1/auth/password/reset")
  public Map<String, Object> resetPassword(@RequestBody ResetPasswordRequest body) {
    var token =
        tokens
            .consume(body.token(), "password_reset")
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired token"));
    users.updatePassword(token.userId(), encoder.encode(body.password()));
    jwt.revokeAll(token.userId());
    users.audit(null, token.userId(), "auth.password_reset", "Password updated");
    return Map.of("ok", true);
  }

  @PostMapping("/api/v1/auth/email/verify")
  public Map<String, Object> verifyEmail(@RequestBody VerifyEmailRequest body) {
    var token =
        tokens
            .consume(body.token(), "email_verify")
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired token"));
    users.markEmailVerified(token.userId());
    users.audit(token.orgId(), token.userId(), "auth.email_verified", token.email());
    return Map.of("ok", true);
  }

  @PostMapping("/api/v1/auth/invite/accept")
  public Map<String, Object> acceptInvite(@RequestBody AcceptInviteRequest body) {
    var token =
        tokens
            .consume(body.token(), "invite")
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired invite"));
    if (token.orgId() == null || token.email() == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invite incomplete");
    }
    var existing = users.findByEmail(token.email());
    String userId;
    if (existing.isPresent()) {
      userId = existing.get().id();
      users.updatePassword(userId, encoder.encode(body.password()));
    } else {
      userId =
          users
              .create(token.email(), encoder.encode(body.password()), body.fullName())
              .id();
    }
    if (supabaseAuth.adminConfigured()) {
      String authId =
          users
              .authUserId(userId)
              .or(() -> supabaseAuth.findUserIdByEmail(token.email()))
              .or(
                  () ->
                      supabaseAuth.createConfirmedUser(
                          token.email(), body.password(), body.fullName()))
              .orElse(null);
      if (authId != null) {
        supabaseAuth.updateUserPassword(authId, body.password());
        users.linkAuthUser(userId, authId);
      }
    }
    if (!users.isMember(token.orgId(), userId)) {
      users.addMember(token.orgId(), userId, token.role() == null ? "agent" : token.role());
      rbac.onMemberAdded(token.orgId(), userId, token.role() == null ? "agent" : token.role());
    }
    users.markEmailVerified(userId);
    users.audit(token.orgId(), userId, "auth.invite_accepted", token.email());
    var user = users.findById(userId).orElseThrow();
    String jwtToken = jwt.issue(user.id(), user.email(), user.fullName());
    return Map.of(
        "token",
        jwtToken,
        "user",
        Map.of("id", user.id(), "email", user.email(), "fullName", user.fullName()),
        "organizations",
        users.listMemberships(user.id()));
  }
}
