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

  private final UserStore users;
  private final boolean apiAuthRequired;

  public OrgAccessService(
      UserStore users,
      @Value("${leadorbit.api-auth-required:false}") boolean apiAuthRequired) {
    this.users = users;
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

  public String requireMembership(String orgId) {
    UserPrincipal user = requireUser();
    if ("legacy-local".equals(user.id())) {
      return user.id();
    }
    if (!users.isMember(orgId, user.id())) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not a member of this organization");
    }
    return user.id();
  }

  public OrgRole requireOrgRole(String orgId) {
    UserPrincipal user = requireUser();
    if ("legacy-local".equals(user.id())) {
      return OrgRole.OWNER;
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
    if ("legacy-local".equals(user.id())) {
      return user.id();
    }
    OrgRole actual = requireOrgRole(orgId);
    if (!actual.isAtLeast(min)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Insufficient role");
    }
    return user.id();
  }
}
