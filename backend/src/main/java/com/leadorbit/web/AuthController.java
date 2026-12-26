package com.leadorbit.web;

import com.leadorbit.email.EmailService;
import com.leadorbit.security.AuthCookieService;
import com.leadorbit.security.JwtService;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.security.RbacBootstrap;
import com.leadorbit.security.RoleTemplates;
import com.leadorbit.security.TokenCrypto;
import com.leadorbit.security.TotpService;
import com.leadorbit.security.UserPrincipal;
import com.leadorbit.store.AuthTokenStore;
import com.leadorbit.store.BillingStore;
import com.leadorbit.store.MfaChallengeStore;
import com.leadorbit.store.OrgInvitationStore;
import com.leadorbit.store.OrganizationStore;
import com.leadorbit.store.UserStore;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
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
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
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

  public record AcceptInviteRequest(@NotBlank String token, String password, String fullName) {}

  public record MfaVerifyRequest(@NotBlank String challengeId, String code, String recoveryCode) {}

  public record MfaCodeRequest(@NotBlank String code) {}

  public record MfaRecoveryRequest(String challengeId, @NotBlank String recoveryCode) {}

  public record ChangePasswordRequest(
      @NotBlank String currentPassword, @NotBlank @Size(min = 8, max = 128) String newPassword) {}

  private final UserStore users;
  private final PasswordEncoder encoder;
  private final JwtService jwt;
  private final OrgAccessService access;
  private final AuthTokenStore tokens;
  private final OrgInvitationStore invitations;
  private final OrganizationStore organizations;
  private final BillingStore billing;
  private final EmailService email;
  private final RbacBootstrap rbac;
  private final TotpService totp;
  private final TokenCrypto crypto;
  private final MfaChallengeStore mfaChallenges;
  private final com.leadorbit.security.SupabaseAuthClient supabaseAuth;
  private final com.leadorbit.security.SupabaseIdentityService supabaseIdentity;
  private final com.leadorbit.security.RecoveryCodeService recoveryCodes;
  private final com.leadorbit.security.MfaPolicyService mfaPolicy;
  private final AuthCookieService authCookies;
  private final String frontendUrl;
  private final String googleClientId;
  private final String googleClientSecret;
  private final String googleRedirectUri;
  private final boolean exposeDevLinks;

  public AuthController(
      UserStore users,
      PasswordEncoder encoder,
      JwtService jwt,
      OrgAccessService access,
      AuthTokenStore tokens,
      OrgInvitationStore invitations,
      OrganizationStore organizations,
      BillingStore billing,
      EmailService email,
      RbacBootstrap rbac,
      TotpService totp,
      TokenCrypto crypto,
      MfaChallengeStore mfaChallenges,
      com.leadorbit.security.SupabaseAuthClient supabaseAuth,
      com.leadorbit.security.SupabaseIdentityService supabaseIdentity,
      com.leadorbit.security.RecoveryCodeService recoveryCodes,
      com.leadorbit.security.MfaPolicyService mfaPolicy,
      AuthCookieService authCookies,
      @Value("${leadorbit.frontend-url:http://127.0.0.1:34127}") String frontendUrl,
      @Value("${leadorbit.google.client-id:}") String googleClientId,
      @Value("${leadorbit.google.client-secret:}") String googleClientSecret,
      @Value("${leadorbit.google.redirect-uri:}") String googleRedirectUri,
      @Value("${leadorbit.auth.expose-dev-links:false}") boolean exposeDevLinks) {
    this.users = users;
    this.encoder = encoder;
    this.jwt = jwt;
    this.access = access;
    this.tokens = tokens;
    this.invitations = invitations;
    this.organizations = organizations;
    this.billing = billing;
    this.email = email;
    this.rbac = rbac;
    this.totp = totp;
    this.crypto = crypto;
    this.mfaChallenges = mfaChallenges;
    this.supabaseAuth = supabaseAuth;
    this.supabaseIdentity = supabaseIdentity;
    this.recoveryCodes = recoveryCodes;
    this.mfaPolicy = mfaPolicy;
    this.authCookies = authCookies;
    this.frontendUrl =
        frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
    this.googleClientId = googleClientId;
    this.googleClientSecret = googleClientSecret;
    this.googleRedirectUri = googleRedirectUri;
    this.exposeDevLinks = exposeDevLinks;
  }

  public record SessionLinkRequest(String fullName, String organizationName) {}

  public record PrepareLoginRequest(@Email @NotBlank String email, @NotBlank String password) {}

  @PostMapping("/api/v1/auth/register")
  public Map<String, Object> register(
      HttpServletRequest request,
      HttpServletResponse response,
      @Valid @RequestBody RegisterRequest body) {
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
      var send = email.sendVerifyEmail(user.email(), verifyUrl);
      emailVerification.put("delivered", send.sent());
      emailVerification.put("provider", send.provider());
      if (!send.sent()) {
        emailVerification.put("deliveryError", send.error());
        if (exposeDevLinks) {
          emailVerification.put("verifyUrl", verifyUrl);
          emailVerification.put(
              "note",
              "Email not delivered — use verifyUrl in development or configure RESEND_API_KEY");
        }
      }
    } catch (Exception e) {
      emailVerification.put("issued", false);
      emailVerification.put("error", "auth token table unavailable");
    }

    users.audit(orgId, user.id(), "auth.register", "Created org " + body.organizationName());
    String token = jwt.issue(user.id(), user.email(), user.fullName());
    authCookies.setSessionCookie(request, response, token);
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
  public Map<String, Object> login(
      HttpServletRequest request,
      HttpServletResponse response,
      @Valid @RequestBody LoginRequest body) {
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
    return issueSession(user, request, response);
  }

  @PostMapping("/api/v1/auth/mfa/verify")
  public Map<String, Object> verifyMfa(
      HttpServletRequest request,
      HttpServletResponse response,
      @Valid @RequestBody MfaVerifyRequest body) {
    String userId =
        mfaChallenges
            .peek(body.challengeId())
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid MFA challenge"));
    if (users.isDeactivated(userId)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is deactivated");
    }
    var user =
        users
            .findById(userId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid MFA challenge"));
    boolean totpOk = body.code() != null && totp.verify(decryptMfaSecret(userId), body.code());
    boolean recoveryOk =
        !totpOk && body.recoveryCode() != null && recoveryCodes.consume(userId, body.recoveryCode());
    if (!totpOk && !recoveryOk && body.code() != null) {
      recoveryOk = recoveryCodes.consume(userId, body.code());
    }
    if (!totpOk && !recoveryOk) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid verification code");
    }
    if (mfaChallenges.consume(body.challengeId()).isEmpty()) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid MFA challenge");
    }
    users.audit(null, userId, recoveryOk ? "auth.mfa_recovery_used" : "auth.mfa_verified", "login");
    return issueSession(user, request, response);
  }

  @GetMapping("/api/v1/auth/providers")
  public Map<String, Object> providers() {
    Map<String, Object> out = new LinkedHashMap<>();
    boolean supabase = supabaseAuth.configured();
    out.put("supabase", supabase);
    out.put(
        "google",
        supabase
            ? supabaseAuth.googleEnabled()
            : (supabaseAuth.googleEnabled()
                || (googleClientId != null
                    && !googleClientId.isBlank()
                    && googleClientSecret != null
                    && !googleClientSecret.isBlank())));
    out.put("facebook", supabaseAuth.facebookEnabled());
    out.put("sso", supabaseAuth.ssoEnabled());
    out.put("mfa", true);
    out.put("supabaseAdmin", supabaseAuth.adminConfigured());
    if (supabase) {
      out.put("supabaseUrl", supabaseAuth.url());
      out.put("supabaseAnonKey", supabaseAuth.anonKey());
    }
    return out;
  }

  @PostMapping("/api/v1/auth/supabase/prepare-login")
  public Map<String, Object> prepareLogin(@Valid @RequestBody PrepareLoginRequest body) {
    if (!supabaseAuth.configured()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Supabase Auth is not configured");
    }
    supabaseIdentity.prepareExistingLogin(body.email(), body.password());
    return Map.of("ok", true);
  }

  @PostMapping({"/api/v1/auth/session", "/api/v1/auth/supabase/link-session"})
  public Map<String, Object> linkSession(
      HttpServletRequest request,
      HttpServletResponse response,
      @RequestBody(required = false) SessionLinkRequest body) {
    if (!supabaseAuth.configured()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Supabase Auth is not configured");
    }
    String accessToken = authCookies.extractToken(request);
    if (accessToken == null || accessToken.isBlank()) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
    }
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
    if (authUser.emailConfirmed()) {
      users.markEmailVerified(user.id());
    }
    if (authUser.hasVerifiedFactor()) {
      users.enableMfa(user.id());
    } else {
      users.disableMfa(user.id());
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
    users.audit(null, user.id(), "auth.login", "session linked");
    authCookies.setSessionCookie(request, response, accessToken, 3600L);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("token", accessToken);
    out.put("user", Map.of("id", user.id(), "email", user.email(), "fullName", user.fullName()));
    out.put("organizations", users.listMemberships(user.id()));
    out.put("emailConfirmed", authUser.emailConfirmed());
    out.put("mfaEnrollmentRequired", mfaPolicy.enrollmentRequired(user.id()));
    return out;
  }

  @GetMapping("/api/v1/auth/mfa/status")
  public Map<String, Object> mfaStatus() {
    UserPrincipal principal = access.requireUser();
    var security = users.security(principal.id());
    return Map.of(
        "enabled",
        security.mfaEnabled(),
        "supabase",
        supabaseAuth.configured(),
        "recoveryCodesRemaining",
        recoveryCodes.remaining(principal.id()),
        "mfaEnrollmentRequired",
        mfaPolicy.enrollmentRequired(principal.id()),
        "mfaRequiredByPolicy",
        mfaPolicy.policyRequiresMfa(principal.id()));
  }

  @GetMapping("/api/v1/auth/google/start")
  public Map<String, Object> googleStart() {
    if (supabaseAuth.configured() || googleClientId == null || googleClientId.isBlank()) {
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
  public Map<String, Object> googleCallback(
      HttpServletRequest request,
      HttpServletResponse response,
      @RequestBody Map<String, String> body) {
    if (supabaseAuth.configured()
        || googleClientId == null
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
      boolean emailVerified = profile.path("email_verified").asBoolean(false);
      String name = profile.path("name").asText(emailAddr);
      if (sub.isBlank() || emailAddr.isBlank() || !emailVerified) {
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
      return issueSession(user, request, response);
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
  public Map<String, Object> confirmMfa(@Valid @RequestBody MfaCodeRequest body) {
    UserPrincipal principal = access.requireUser();
    var security = users.security(principal.id());
    String secret = security.mfaSecretEnc() == null ? "" : crypto.decrypt(security.mfaSecretEnc());
    if (!totp.verify(secret, body.code())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid verification code");
    }
    users.enableMfa(principal.id());
    users.audit(null, principal.id(), "auth.mfa_enabled", "totp");
    return Map.of("ok", true, "recoveryCodes", recoveryCodes.rotate(principal.id()));
  }

  @PostMapping("/api/v1/auth/mfa/recovery-codes")
  public Map<String, Object> rotateRecoveryCodes(
      HttpServletRequest request, @RequestBody(required = false) MfaCodeRequest body) {
    UserPrincipal principal = access.requireUser();
    if (supabaseAuth.configured()) {
      String header = request.getHeader(HttpHeaders.AUTHORIZATION);
      String access = header != null && header.startsWith("Bearer ") ? header.substring(7).trim() : "";
      var authUser =
          supabaseAuth
              .userFromAccessToken(access)
              .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid session"));
      if (!authUser.hasVerifiedFactor() || authUser.mfaRequired()) {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Complete MFA before creating recovery codes");
      }
      users.enableMfa(principal.id());
    } else {
      if (!users.security(principal.id()).mfaEnabled()) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enable MFA before creating recovery codes");
      }
      String code = body == null ? "" : body.code();
      if (!totp.verify(decryptMfaSecret(principal.id()), code)) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid verification code");
      }
    }
    users.audit(null, principal.id(), "auth.mfa_recovery_rotated", "recovery codes");
    return Map.of("recoveryCodes", recoveryCodes.rotate(principal.id()));
  }

  @PostMapping("/api/v1/auth/mfa/recovery")
  public Map<String, Object> recoverMfa(
      HttpServletRequest request,
      HttpServletResponse response,
      @Valid @RequestBody MfaRecoveryRequest body) {
    if (body.challengeId() != null && !body.challengeId().isBlank() && !"supabase".equals(body.challengeId())) {
      return verifyMfa(request, response, new MfaVerifyRequest(body.challengeId(), null, body.recoveryCode()));
    }
    if (!supabaseAuth.configured()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Recovery code is required with the MFA challenge");
    }
    String token = authCookies.extractToken(request);
    if (token == null || token.isBlank()) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
    }
    var authUser =
        supabaseAuth
            .userFromAccessToken(token)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid session"));
    var user =
        users
            .findByAuthUserId(authUser.id())
            .or(() -> users.findByEmail(authUser.email()))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid session"));
    if (users.isDeactivated(user.id())) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is deactivated");
    }
    if (!recoveryCodes.consume(user.id(), body.recoveryCode())) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid verification code");
    }
    users.authUserId(user.id()).ifPresent(supabaseAuth::unenrollAllFactors);
    users.disableMfa(user.id());
    recoveryCodes.clear(user.id());
    users.audit(null, user.id(), "auth.mfa_recovery_used", "factor reset");
    return Map.of("ok", true, "mfaReset", true, "mfaEnrollmentRequired", mfaPolicy.enrollmentRequired(user.id()));
  }

  @PostMapping("/api/v1/auth/mfa/disable")
  public Map<String, Object> disableMfa(
      HttpServletRequest request, @RequestBody(required = false) MfaCodeRequest body) {
    UserPrincipal principal = access.requireUser();
    if (mfaPolicy.policyRequiresMfa(principal.id())) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "MFA is required for this account");
    }
    if (supabaseAuth.configured()) {
      String header = request.getHeader(HttpHeaders.AUTHORIZATION);
      if (header == null || !header.startsWith("Bearer ")) {
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
      }
      var authUser =
          supabaseAuth
              .userFromAccessToken(header.substring(7).trim())
              .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid session"));
      if (authUser.hasVerifiedFactor()) {
        users.authUserId(principal.id()).ifPresent(supabaseAuth::unenrollAllFactors);
      }
    } else {
      if (body == null || body.code() == null || body.code().isBlank()) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Verification code is required");
      }
      var security = users.security(principal.id());
      String secret = security.mfaSecretEnc() == null ? "" : crypto.decrypt(security.mfaSecretEnc());
      if (!totp.verify(secret, body.code())) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid verification code");
      }
    }
    users.disableMfa(principal.id());
    recoveryCodes.clear(principal.id());
    users.audit(null, principal.id(), "auth.mfa_disabled", "totp");
    return Map.of("ok", true);
  }

  @PostMapping("/api/v1/auth/sessions/revoke-all")
  public Map<String, Object> revokeAllSessions(
      HttpServletRequest request, HttpServletResponse response) {
    UserPrincipal principal = access.requireUser();
    jwt.revokeAll(principal.id());
    users.authUserId(principal.id()).ifPresent(supabaseAuth::logoutAllSessions);
    String token = authCookies.extractToken(request);
    if (token != null && !token.isBlank()) {
      supabaseAuth.logoutAccessToken(token, true);
    }
    authCookies.clearSessionCookie(request, response);
    users.audit(null, principal.id(), "auth.sessions_revoked", "all");
    return Map.of("ok", true);
  }

  private Map<String, Object> issueSession(
      UserStore.User user, HttpServletRequest request, HttpServletResponse response) {
    users.touchLastLogin(user.id());
    String token = jwt.issue(user.id(), user.email(), user.fullName());
    authCookies.setSessionCookie(request, response, token);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("token", token);
    out.put(
        "user",
        Map.of("id", user.id(), "email", user.email(), "fullName", user.fullName()));
    out.put("organizations", users.listMemberships(user.id()));
    out.put("mfaEnrollmentRequired", mfaPolicy.enrollmentRequired(user.id()));
    users.audit(null, user.id(), "auth.login", "session issued");
    return out;
  }

  private String decryptMfaSecret(String userId) {
    var security = users.security(userId);
    return security.mfaSecretEnc() == null ? "" : crypto.decrypt(security.mfaSecretEnc());
  }

  @GetMapping("/api/v1/auth/me")
  public Map<String, Object> me() {
    UserPrincipal principal = access.requireAuthenticatedUser();
    return Map.of(
        "user",
        Map.of("id", principal.id(), "email", principal.email(), "fullName", principal.fullName()),
        "organizations",
        users.listMemberships(principal.id()),
        "mfaEnrollmentRequired",
        mfaPolicy.enrollmentRequired(principal.id()));
  }

  @PostMapping("/api/v1/auth/logout")
  public Map<String, Object> logout(HttpServletRequest request, HttpServletResponse response) {
    String token = authCookies.extractToken(request);
    if (token != null && !token.isBlank()) {
      try {
        Claims claims = jwt.parse(token);
        jwt.revoke(claims);
      } catch (Exception ignored) {
        supabaseAuth.logoutAccessToken(token, false);
      }
    }
    authCookies.clearSessionCookie(request, response);
    return Map.of("ok", true);
  }

  @PostMapping("/api/v1/auth/password/forgot")
  public Map<String, Object> forgotPassword(@Valid @RequestBody EmailRequest body) {
    if (supabaseAuth.configured()) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "Reset your password with Supabase Auth");
    }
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
        if (exposeDevLinks) {
          out.put("delivered", send.sent());
          out.put("provider", send.provider());
          if (!send.sent()) {
            out.put("deliveryError", send.error());
            out.put("resetUrl", resetUrl);
            out.put(
                "note",
                "Email not delivered — configure RESEND_API_KEY or use resetUrl in development");
          }
        }
      } catch (Exception e) {
        if (exposeDevLinks) {
          out.put("note", "Password reset token storage unavailable on this database");
        }
      }
      users.audit(null, user.get().id(), "auth.password_forgot", user.get().email());
    }
    return out;
  }

  @PostMapping("/api/v1/auth/password/reset")
  public Map<String, Object> resetPassword(@Valid @RequestBody ResetPasswordRequest body) {
    if (supabaseAuth.configured()) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "Reset your password with Supabase Auth");
    }
    var token =
        tokens
            .consume(body.token(), "password_reset")
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired token"));
    users.updatePassword(token.userId(), encoder.encode(body.password()));
    jwt.revokeAll(token.userId());
    users.authUserId(token.userId()).ifPresent(supabaseAuth::logoutAllSessions);
    users.audit(null, token.userId(), "auth.password_reset", "Password updated");
    return Map.of("ok", true);
  }

  @PostMapping("/api/v1/auth/password/change")
  public Map<String, Object> changePassword(
      HttpServletRequest request, @Valid @RequestBody ChangePasswordRequest body) {
    UserPrincipal principal = access.requireUser();
    if (users.isDeactivated(principal.id())) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is deactivated");
    }
    var user =
        users
            .findById(principal.id())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required"));
    boolean currentOk;
    if (supabaseAuth.configured()) {
      currentOk = supabaseAuth.verifyPassword(user.email(), body.currentPassword());
    } else {
      currentOk = encoder.matches(body.currentPassword(), user.passwordHash());
    }
    if (!currentOk) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Current password is incorrect");
    }
    String access = authCookies.extractToken(request);
    if (access == null) access = "";
    if (supabaseAuth.configured()) {
      if (!supabaseAuth.updatePasswordWithAccessToken(access, body.newPassword())) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not update password");
      }
      supabaseAuth.logoutOtherSessions(access);
    }
    users.updatePassword(user.id(), encoder.encode(body.newPassword()));
    try {
      jwt.revokeOthers(user.id(), jwt.parse(access).getId());
    } catch (Exception ignored) {
      jwt.revokeAll(user.id());
    }
    users.audit(null, user.id(), "auth.password_changed", "Password updated");
    return Map.of("ok", true);
  }

  @PostMapping("/api/v1/auth/password/revoke-after-reset")
  public Map<String, Object> revokeAfterReset(
      HttpServletRequest request, HttpServletResponse response) {
    String access = authCookies.extractToken(request);
    if (access == null || access.isBlank()) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
    }
    if (supabaseAuth.configured()) {
      var authUser =
          supabaseAuth
              .userFromAccessToken(access)
              .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid session"));
      users
          .findByAuthUserId(authUser.id())
          .or(() -> users.findByEmail(authUser.email()))
          .ifPresent(
              user -> {
                jwt.revokeAll(user.id());
                users.authUserId(user.id()).ifPresent(supabaseAuth::logoutAllSessions);
                users.audit(null, user.id(), "auth.password_reset", "Password updated");
              });
      supabaseAuth.logoutAccessToken(access, true);
    }
    authCookies.clearSessionCookie(request, response);
    return Map.of("ok", true);
  }

  @GetMapping("/api/v1/auth/activity")
  public Map<String, Object> loginActivity() {
    UserPrincipal principal = access.requireUser();
    return Map.of("items", users.listAuthActivity(principal.id(), 20));
  }

  @PostMapping("/api/v1/auth/email/verify")
  public Map<String, Object> verifyEmail(@Valid @RequestBody VerifyEmailRequest body) {
    var token =
        tokens
            .consume(body.token(), "email_verify")
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired token"));
    users.markEmailVerified(token.userId());
    users.audit(token.orgId(), token.userId(), "auth.email_verified", token.email());
    return Map.of("ok", true);
  }

  @Transactional
  @PostMapping("/api/v1/auth/invite/accept")
  public Map<String, Object> acceptInvite(
      HttpServletRequest request,
      HttpServletResponse response,
      @Valid @RequestBody AcceptInviteRequest body) {
    String tokenHash = AuthTokenStore.hash(body.token());
    var invitation = invitations.findByTokenHash(tokenHash);
    String orgId;
    String invitedEmail;
    String invitedRole;

    if (invitation.isPresent()) {
      var row = invitation.get();
      orgId = row.orgId();
      invitedEmail = row.email();
      invitedRole = row.role();
      if (orgId != null && !users.isOrgActive(orgId)) {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "The invited organization is no longer available");
      }
      if (!"pending".equals(row.status()) || !row.expiresAt().isAfter(Instant.now())) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invitation is no longer valid");
      }
    } else {
      // Backward compatibility for links issued before first-class invitation records existed.
      var legacy = tokens.peek(body.token(), "invite")
          .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired invite"));
      orgId = legacy.orgId();
      invitedEmail = legacy.email();
      invitedRole = legacy.role();
    }

    if (orgId == null || invitedEmail == null || invitedRole == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invite incomplete");
    }
    if (!users.isOrgActive(orgId)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "The invited organization is no longer available");
    }
    String normalizedRoleCode = RoleTemplates.fromLegacyRole(invitedRole);
    if (!RoleTemplates.SYSTEM_CODES.contains(normalizedRoleCode)
        || RoleTemplates.OWNER.equals(normalizedRoleCode)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid invitation role");
    }

    UserStore.User user = null;
    String supabaseAccessToken = null;
    boolean createNewLocalUser = false;
    if (supabaseAuth.configured()) {
      String header = request.getHeader(HttpHeaders.AUTHORIZATION);
      if (header == null || !header.startsWith("Bearer ")) {
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,
            "Sign in or create a LeadOrbit account with the invited email before accepting");
      }
      supabaseAccessToken = header.substring(7).trim();
      var authUser = supabaseAuth.userFromAccessToken(supabaseAccessToken)
          .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid Supabase session"));
      if (!authUser.emailConfirmed() || authUser.mfaRequired()) {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN,
            "Confirm your email and complete MFA before accepting this invitation");
      }
      if (!invitedEmail.equalsIgnoreCase(authUser.email())) {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN,
            "Sign in with the email address that received this invitation");
      }
      user = supabaseIdentity.linkOrCreate(authUser, null);
    } else {
      var existing = users.findByEmail(invitedEmail);
      if (existing.isPresent()) {
        UserPrincipal principal = access.requireUser();
        if (!invitedEmail.equalsIgnoreCase(principal.email())) {
          throw new ResponseStatusException(HttpStatus.FORBIDDEN,
              "Sign in with the email address that received this invitation");
        }
        user = users.findById(principal.id())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User not found"));
      } else {
        if (body.password() == null || body.password().length() < 8
            || body.fullName() == null || body.fullName().trim().length() < 2) {
          throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
              "A name and a password of at least 8 characters are required to create an account");
        }
        createNewLocalUser = true;
      }
    }

    if (user != null) {
      if (users.isDeactivated(user.id())) {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is deactivated");
      }
      if (users.isMember(orgId, user.id())) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, "This account is already a member");
      }
    }

    var authToken = tokens.consume(body.token(), "invite")
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invitation token is invalid or expired"));
    if (!orgId.equals(authToken.orgId())
        || !invitedEmail.equalsIgnoreCase(authToken.email())
        || !invitedRole.equals(authToken.role())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invitation token does not match this organization invitation");
    }
    if (invitation.isPresent() && !invitations.markAcceptedByTokenHash(tokenHash)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invitation is invalid, expired, or already used");
    }

    if (createNewLocalUser) {
      user = users.create(invitedEmail, encoder.encode(body.password()), body.fullName().trim());
    }

    String legacyRole = RoleTemplates.toLegacyRole(normalizedRoleCode);
    users.addMember(orgId, user.id(), legacyRole);
    rbac.onMemberAdded(orgId, user.id(), normalizedRoleCode);
    users.markEmailVerified(user.id());
    users.audit(orgId, user.id(), "auth.invite_accepted", invitedEmail);
    if (invitation.isPresent()) {
      var acceptedInvitation = invitation.get();
      String orgName =
          organizations
              .find(orgId)
              .map(row -> String.valueOf(row.get("name")))
              .orElse("your organization");
      users.findById(acceptedInvitation.inviterId()).ifPresent(inviter -> {
        String inviterEmail = inviter.email();
        Runnable notification = () -> email.send(
            inviterEmail,
            "Your LeadOrbit invitation was accepted",
            "<p>" + escapeHtml(invitedEmail) + " accepted your invitation to <strong>"
                + escapeHtml(orgName) + "</strong>.</p>",
            invitedEmail + " accepted your LeadOrbit invitation to " + orgName + ".");
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
          TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              notification.run();
            }
          });
        } else {
          notification.run();
        }
      });
    }
    String sessionToken =
        supabaseAuth.configured()
            ? supabaseAccessToken
            : jwt.issue(user.id(), user.email(), user.fullName());
    if (supabaseAuth.configured()) {
      authCookies.setSessionCookie(request, response, sessionToken, 3600L);
    } else {
      authCookies.setSessionCookie(request, response, sessionToken);
    }
    return Map.of(
        "token", sessionToken,
        "orgId", orgId,
        "user", Map.of("id", user.id(), "email", user.email(), "fullName", user.fullName()),
        "organizations", users.listMemberships(user.id()));
  }

  private static String escapeHtml(String value) {
    if (value == null) return "";
    return value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;");
  }
}
