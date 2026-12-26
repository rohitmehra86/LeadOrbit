package com.leadorbit.security;

import com.leadorbit.store.UserStore;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Maps a verified Supabase Auth user onto the existing LeadOrbit user row.
 * Organization membership stays keyed by lo_users.id.
 */
@Service
public class SupabaseIdentityService {

  private final SupabaseAuthClient auth;
  private final UserStore users;
  private final PasswordEncoder encoder;

  public SupabaseIdentityService(
      SupabaseAuthClient auth, UserStore users, PasswordEncoder encoder) {
    this.auth = auth;
    this.users = users;
    this.encoder = encoder;
  }

  public boolean configured() {
    return auth.configured();
  }

  public Optional<UserPrincipal> principalForAccessToken(String accessToken) {
    Optional<SupabaseAuthClient.AuthUser> verified = auth.userFromAccessToken(accessToken);
    if (verified.isEmpty()) {
      return Optional.empty();
    }
    SupabaseAuthClient.AuthUser authUser = verified.get();
    if (authUser.mfaRequired() || !authUser.emailConfirmed()) {
      return Optional.empty();
    }
    UserStore.User local = linkOrCreate(authUser, null);
    if (users.isDeactivated(local.id())) {
      return Optional.empty();
    }
    return Optional.of(new UserPrincipal(local.id(), local.email(), local.fullName()));
  }

  public UserStore.User requireLinkedUser(String accessToken) {
    SupabaseAuthClient.AuthUser authUser =
        auth.userFromAccessToken(accessToken)
            .orElseThrow(
                () -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid session"));
    if (authUser.mfaRequired()) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "MFA verification required");
    }
    if (!authUser.emailConfirmed()) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Confirm your email before signing in");
    }
    UserStore.User local = linkOrCreate(authUser, null);
    if (users.isDeactivated(local.id())) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is deactivated");
    }
    return local;
  }

  public UserStore.User linkOrCreate(SupabaseAuthClient.AuthUser authUser, String fullName) {
    if (!authUser.emailConfirmed()) {
      throw new ResponseStatusException(
          HttpStatus.FORBIDDEN, "Verify your email address before signing in");
    }
    Optional<UserStore.User> byAuth = users.findByAuthUserId(authUser.id());
    if (byAuth.isPresent()) {
      return byAuth.get();
    }
    Optional<UserStore.User> byEmail = users.findByEmail(authUser.email());
    if (byEmail.isPresent()) {
      Optional<String> existingAuthId = users.authUserId(byEmail.get().id());
      if (existingAuthId.isPresent() && !existingAuthId.get().equals(authUser.id())) {
        throw new ResponseStatusException(
            HttpStatus.CONFLICT,
            "This email is already linked to another sign-in identity");
      }
      users.linkAuthUser(byEmail.get().id(), authUser.id());
      return byEmail.get();
    }
    String name =
        fullName == null || fullName.isBlank()
            ? (authUser.fullName() == null || authUser.fullName().isBlank()
                ? authUser.email()
                : authUser.fullName())
            : fullName;
    UserStore.User created =
        users.create(authUser.email(), encoder.encode(UUID.randomUUID().toString()), name);
    users.linkAuthUser(created.id(), authUser.id());
    if (authUser.emailConfirmed()) {
      users.markEmailVerified(created.id());
    }
    return created;
  }

  /**
   * Creates the Supabase Auth user for an existing LeadOrbit account when the current
   * password matches. Organization membership is not changed.
   */
  public void prepareExistingLogin(String email, String password) {
    if (!auth.adminConfigured()) {
      return;
    }
    Optional<UserStore.User> existing = users.findByEmail(email);
    if (existing.isEmpty() || users.authUserId(existing.get().id()).isPresent()) {
      return;
    }
    if (users.isDeactivated(existing.get().id())) {
      return;
    }
    if (!encoder.matches(password, existing.get().passwordHash())) {
      return;
    }
    String authId =
        auth.findUserIdByEmail(email)
            .or(
                () ->
                    auth.importUserWithPasswordHash(
                        email, existing.get().passwordHash(), existing.get().fullName()))
            .or(() -> auth.createConfirmedUser(email, password, existing.get().fullName()))
            .orElse(null);
    if (authId != null) {
      users.linkAuthUser(existing.get().id(), authId);
    }
  }
}
