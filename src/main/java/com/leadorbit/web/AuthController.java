package com.leadorbit.web;

import com.leadorbit.security.JwtService;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.security.UserPrincipal;
import com.leadorbit.store.UserStore;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.LinkedHashMap;
import java.util.Map;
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

  private final UserStore users;
  private final PasswordEncoder encoder;
  private final JwtService jwt;
  private final OrgAccessService access;

  public AuthController(
      UserStore users, PasswordEncoder encoder, JwtService jwt, OrgAccessService access) {
    this.users = users;
    this.encoder = encoder;
    this.jwt = jwt;
    this.access = access;
  }

  @PostMapping("/api/v1/auth/register")
  public Map<String, Object> register(@RequestBody RegisterRequest body) {
    if (users.findByEmail(body.email()).isPresent()) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Email already registered");
    }
    var user = users.create(body.email(), encoder.encode(body.password()), body.fullName());
    String orgId = users.createOrg(body.organizationName());
    users.addMember(orgId, user.id(), "owner");
    users.audit(orgId, user.id(), "auth.register", "Created org " + body.organizationName());
    String token = jwt.issue(user.id(), user.email(), user.fullName());
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("token", token);
    out.put(
        "user",
        Map.of("id", user.id(), "email", user.email(), "fullName", user.fullName()));
    out.put("organizations", users.listMemberships(user.id()));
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
}
