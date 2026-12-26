package com.leadorbit.security;

import com.leadorbit.store.UserStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OrgAccessService {

  public record OrgAccess(String orgId, String userId, OrgRole role) {}

  private final UserStore users;
  private final MfaPolicyService mfaPolicy;
  private final boolean apiAuthRequired;

  public OrgAccessService(
      UserStore users,
      MfaPolicyService mfaPolicy,
      @Value("${leadorbit.api-auth-required:false}") boolean apiAuthRequired) {
    this.users = users;
    this.mfaPolicy = mfaPolicy;
    this.apiAuthRequired = apiAuthRequired;
  }

  public UserPrincipal requireUser() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.getPrincipal() instanceof UserPrincipal principal) {
      return principal;
    }
    if (!apiAuthRequired) {
      return new UserPrincipal("legacy-local", "legacy@local", "Legacy");
    }
    throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
  }

  /** Always requires a real authenticated principal — never falls back to legacy-local. */
  public UserPrincipal requireAuthenticatedUser() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.getPrincipal() instanceof UserPrincipal principal) {
      return principal;
    }
    throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
  }

  public String requireMembership(String orgId) {
    return requireOrgAccess(orgId).userId();
  }

  /** Membership + role for APIs that need both (e.g. AI BYOK, drafts). */
  public OrgAccess requireOrgAccess(String orgId) {
    UserPrincipal user = requireUser();
    if (!users.isOrgActive(orgId)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found");
    }
    if ("legacy-local".equals(user.id())) {
      return new OrgAccess(orgId, user.id(), OrgRole.OWNER);
    }
    if (users.isDeactivated(user.id())) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is deactivated");
    }
    mfaPolicy.enforce(user.id());
    if (!users.isActiveMember(orgId, user.id())) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not a member of this organization");
    }
    OrgRole role = requireOrgRole(orgId);
    return new OrgAccess(orgId, user.id(), role);
  }

  /** Explicit user+org check used by controllers that already resolved the user id. */
  public OrgAccess requireMembership(String orgId, String userId) {
    UserPrincipal user = requireUser();
    if (!users.isOrgActive(orgId)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found");
    }
    if (!"legacy-local".equals(user.id()) && !user.id().equals(userId)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "User mismatch");
    }
    if ("legacy-local".equals(user.id())) {
      return new OrgAccess(orgId, user.id(), OrgRole.OWNER);
    }
    if (users.isDeactivated(user.id())) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is deactivated");
    }
    mfaPolicy.enforce(user.id());
    if (!users.isActiveMember(orgId, userId)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not a member of this organization");
    }
    return new OrgAccess(orgId, userId, requireOrgRole(orgId));
  }

  public OrgRole requireOrgRole(String orgId) {
    UserPrincipal user = requireUser();
    if (!users.isOrgActive(orgId)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found");
    }
    if ("legacy-local".equals(user.id())) {
      return OrgRole.OWNER;
    }
    if (users.isDeactivated(user.id())) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Account is deactivated");
    }
    mfaPolicy.enforce(user.id());
    if (!users.isActiveMember(orgId, user.id())) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not a member of this organization");
    }
    String role =
        users
            .roleInOrg(orgId, user.id())
            .orElseThrow(
                () ->
                    new ResponseStatusException(
                        HttpStatus.FORBIDDEN, "Not a member of this organization"));
    return OrgRole.parse(role);
  }

  public String requireRole(String orgId, String... roles) {
    UserPrincipal user = requireUser();
    if (!users.isOrgActive(orgId)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found");
    }
    if ("legacy-local".equals(user.id())) {
      return user.id();
    }
    OrgRole actual = requireOrgRole(orgId);
    for (String allowed : roles) {
      if (allowed.equalsIgnoreCase(actual.name())) {
        return user.id();
      }
    }
    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Insufficient role");
  }

  /**
   * Like {@link #requireRole} but never accepts the legacy anonymous principal. Meta Connect
   * must always be bound to a real LeadOrbit user even when {@code API_AUTH_REQUIRED=false}.
   */
  public String requireAuthenticatedRole(String orgId, String... roles) {
    UserPrincipal user = requireUser();
    if ("legacy-local".equals(user.id())) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
    }
    OrgRole actual = requireOrgRole(orgId);
    for (String allowed : roles) {
      if (allowed.equalsIgnoreCase(actual.name())) {
        return user.id();
      }
    }
    throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Insufficient role");
  }

  public String requireMinRole(String orgId, OrgRole min) {
    UserPrincipal user = requireUser();
    if (!users.isOrgActive(orgId)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found");
    }
    if ("legacy-local".equals(user.id())) {
      return user.id();
    }
    OrgRole actual = requireOrgRole(orgId);
    if (!actual.isAtLeast(min)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Insufficient role");
    }
    return user.id();
  }

  /**
   * Authenticated org member at or above {@code min}. Rejects the legacy anonymous principal so
   * Meta Connect / publish always bind to a real LeadOrbit login.
   */
  public String requireAuthenticatedMinRole(String orgId, OrgRole min) {
    UserPrincipal user = requireUser();
    if ("legacy-local".equals(user.id())) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
    }
    OrgRole actual = requireOrgRole(orgId);
    if (!actual.isAtLeast(min)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Insufficient role");
    }
    return user.id();
  }
}
