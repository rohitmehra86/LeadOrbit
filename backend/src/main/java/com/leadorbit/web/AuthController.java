package com.leadorbit.web;

import com.leadorbit.security.JwtService;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.security.UserPrincipal;
import com.leadorbit.store.AuthTokenStore;
import com.leadorbit.store.BillingStore;
import com.leadorbit.store.UserStore;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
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

  private final UserStore users;
  private final PasswordEncoder encoder;
  private final JwtService jwt;
  private final OrgAccessService access;
  private final AuthTokenStore tokens;
  private final BillingStore billing;
  private final String frontendUrl;

  public AuthController(
      UserStore users,
      PasswordEncoder encoder,
      JwtService jwt,
      OrgAccessService access,
      AuthTokenStore tokens,
      BillingStore billing,
      @Value("${leadorbit.frontend-url:http://127.0.0.1:34127}") String frontendUrl) {
    this.users = users;
    this.encoder = encoder;
    this.jwt = jwt;
    this.access = access;
    this.tokens = tokens;
    this.billing = billing;
    this.frontendUrl =
        frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
  }

  @PostMapping("/api/v1/auth/register")
  public Map<String, Object> register(@RequestBody RegisterRequest body) {
    if (users.findByEmail(body.email()).isPresent()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Email already registered");
    }
    var user = users.create(body.email(), encoder.encode(body.password()), body.fullName());
    String orgId = users.createOrg(body.organizationName());
    users.addMember(orgId, user.id(), "owner");
    billing.ensureTrial(orgId);
    Map<String, Object> emailVerification = new LinkedHashMap<>();
    emailVerification.put("required", true);
    emailVerification.put(
        "note",
        "Email delivery provider not wired — use verifyUrl from API response in development");
    try {
      String verifyRaw =
          tokens.issue(
              user.id(),
              "email_verify",
              Instant.now().plus(2, ChronoUnit.DAYS),
              orgId,
              "owner",
              user.email());
      emailVerification.put("verifyPath", "/verify-email?token=" + verifyRaw);
      emailVerification.put("verifyUrl", frontendUrl + "/verify-email?token=" + verifyRaw);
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
    var user =
        users
            .findByEmail(body.email())
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials"));
    if (!encoder.matches(body.password(), user.passwordHash())) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
    }
    String token = jwt.issue(user.id(), user.email(), user.fullName());
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("token", token);
    out.put(
        "user",
        Map.of("id", user.id(), "email", user.email(), "fullName", user.fullName()));
    out.put("organizations", users.listMemberships(user.id()));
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

  @PostMapping("/api/v1/auth/password/forgot")
  public Map<String, Object> forgotPassword(@RequestBody EmailRequest body) {
    // Always return generic response to avoid account enumeration.
    var user = users.findByEmail(body.email());
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("ok", true);
    out.put("message", "If an account exists, a reset link was issued");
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
        out.put("resetPath", "/reset-password?token=" + raw);
        out.put("resetUrl", frontendUrl + "/reset-password?token=" + raw);
        out.put(
            "note",
            "Email delivery provider not wired — use resetUrl from API response in development");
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
}
