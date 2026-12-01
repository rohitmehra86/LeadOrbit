package com.leadorbit.web;

import com.leadorbit.security.OrgAccessService;
import com.leadorbit.security.UserPrincipal;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.MetaConnectionStore;
import com.leadorbit.store.PropertyStore;
import com.leadorbit.store.UserStore;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Validated
public class OrgApiController {

  public record CreateOrgRequest(@NotBlank @Size(min = 2, max = 120) String name) {}

  public record InviteMemberRequest(
      @NotBlank String email, @NotBlank @Size(min = 2, max = 32) String role) {}

  private final OrgAccessService access;
  private final UserStore users;
  private final LeadStore leads;
  private final PropertyStore properties;
  private final MetaConnectionStore connections;

  public OrgApiController(
      OrgAccessService access,
      UserStore users,
      LeadStore leads,
      PropertyStore properties,
      MetaConnectionStore connections) {
    this.access = access;
    this.users = users;
    this.leads = leads;
    this.properties = properties;
    this.connections = connections;
  }

  @PostMapping("/api/v1/orgs")
  public Map<String, Object> createOrg(@RequestBody CreateOrgRequest body) {
    UserPrincipal principal = access.requireUser();
    String orgId = users.createOrg(body.name());
    users.addMember(orgId, principal.id(), "owner");
    users.audit(orgId, principal.id(), "org.create", body.name());
    return Map.of("id", orgId, "name", body.name(), "role", "owner");
  }

  @GetMapping("/api/v1/orgs/{orgId}/dashboard")
  public Map<String, Object> dashboard(@PathVariable String orgId) {
    access.requireMembership(orgId);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("leadCount", leads.countLeads(orgId));
    out.put("campaignCount", leads.countLaunchPlans(orgId));
    out.put("propertyCount", properties.list(orgId).size());
    out.put("meta", connections.toPublic(orgId));
    out.put("recentCampaigns", leads.listLaunchPlans(orgId).stream().limit(5).toList());
    out.put("recentLeads", leads.listLeads(orgId).stream().limit(8).toList());
    out.put("pipeline", leads.pipelineCounts(orgId));
    return out;
  }

  @GetMapping("/api/v1/orgs/{orgId}/members")
  public Map<String, Object> members(@PathVariable String orgId) {
    access.requireMembership(orgId);
    var items =
        users.listOrgMembers(orgId).stream()
            .map(
                u ->
                    Map.of(
                        "id",
                        u.id(),
                        "email",
                        u.email(),
                        "fullName",
                        u.fullName(),
                        "role",
                        users.roleInOrg(orgId, u.id()).orElse("agent")))
            .toList();
    return Map.of("items", items);
  }

  @PostMapping("/api/v1/orgs/{orgId}/members")
  public Map<String, Object> invite(@PathVariable String orgId, @RequestBody InviteMemberRequest body) {
    access.requireRole(orgId, "owner", "admin");
    String role = body.role().toLowerCase();
    if (!role.equals("admin") && !role.equals("agent")) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "role must be admin or agent");
    }
    var user =
        users
            .findByEmail(body.email())
            .orElseThrow(
                () ->
                    new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "User must register before being added"));
    if (users.isMember(orgId, user.id())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Already a member");
    }
    users.addMember(orgId, user.id(), role);
    users.audit(orgId, access.requireUser().id(), "org.invite", user.email() + " as " + role);
    return Map.of("ok", true, "userId", user.id(), "role", role);
  }

  @GetMapping("/api/v1/orgs/{orgId}/settings")
  public Map<String, Object> settings(@PathVariable String orgId) {
    access.requireMembership(orgId);
    String role = users.roleInOrg(orgId, access.requireUser().id()).orElse("agent");
    return Map.of(
        "orgId",
        orgId,
        "role",
        role,
        "meta",
        connections.toPublic(orgId),
        "memberships",
        users.listMemberships(access.requireUser().id()));
  }
}
