package com.leadorbit.web;

import com.leadorbit.meta.MetaLeadFeedback;
import com.leadorbit.security.AccessContext;
import com.leadorbit.security.AuthorizationService;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.LeadShareStore;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.RbacStore;
import com.leadorbit.store.UserStore;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Validated
public class CrmApiController {

  private static final Set<String> STAGES =
      Set.of("new", "contacted", "qualified", "site_visit", "negotiation", "won", "lost");

  public record CrmUpdateRequest(
      String stage, String assignedUserId, String propertyId, String notes, String nextFollowUp) {}

  public record ActivityRequest(@NotBlank String activityType, String body) {}

  public record ShareRequest(String userId, String teamId) {}

  private final OrgAccessService access;
  private final AuthorizationService authz;
  private final LeadStore leads;
  private final UserStore users;
  private final LeadShareStore shares;
  private final RbacStore rbac;
  private final MetaLeadFeedback metaFeedback;

  public CrmApiController(
      OrgAccessService access,
      AuthorizationService authz,
      LeadStore leads,
      UserStore users,
      LeadShareStore shares,
      RbacStore rbac,
      MetaLeadFeedback metaFeedback) {
    this.metaFeedback = metaFeedback;
    this.access = access;
    this.authz = authz;
    this.leads = leads;
    this.users = users;
    this.shares = shares;
    this.rbac = rbac;
  }

  @GetMapping("/api/v1/orgs/{orgId}/crm/pipeline")
  public Map<String, Object> pipeline(@PathVariable String orgId) {
    AccessContext ctx = authz.requirePermission(orgId, "leads.view");
    var items = authz.visibleLeads(orgId);
    Map<String, Integer> counts = new java.util.LinkedHashMap<>();
    for (String stage :
        java.util.List.of(
            "new", "contacted", "qualified", "site_visit", "negotiation", "won", "lost")) {
      counts.put(stage, 0);
    }
    for (var lead : items) {
      counts.merge(lead.stage() == null ? "new" : lead.stage(), 1, Integer::sum);
    }
    return Map.of(
        "counts",
        counts,
        "items",
        items.stream().map(lead -> authz.presentLead(ctx, lead)).toList());
  }

  @GetMapping("/api/v1/orgs/{orgId}/leads/{leadId}")
  public Map<String, Object> getLead(@PathVariable String orgId, @PathVariable String leadId) {
    AccessContext ctx = authz.requirePermission(orgId, "leads.view");
    authz.requireLeadAccess(orgId, leadId);
    var lead =
        leads
            .findLead(orgId, leadId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Lead not found"));
    return Map.of(
        "item",
        authz.presentLead(ctx, lead),
        "activities",
        ctx.has("leads.view_activity") ? leads.listActivities(orgId, leadId) : java.util.List.of());
  }

  @PutMapping("/api/v1/orgs/{orgId}/leads/{leadId}")
  public Map<String, Object> updateLead(
      @PathVariable String orgId,
      @PathVariable String leadId,
      @RequestBody CrmUpdateRequest body) {
    AccessContext ctx = authz.requirePermission(orgId, "leads.edit");
    String userId = ctx.userId();
    authz.requireLeadAccess(orgId, leadId);
    var existing =
        leads
            .findLead(orgId, leadId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Lead not found"));
    if (body.stage() != null && !STAGES.contains(body.stage())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid stage");
    }
    if (body.stage() != null) {
      authz.requirePermission(orgId, "leads.update_status");
    }
    if (body.assignedUserId() != null && !body.assignedUserId().isBlank()) {
      authz.requirePermission(orgId, "leads.assign");
      if (!users.isMember(orgId, body.assignedUserId())) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Assignee must be an org member");
      }
      authz.requireAssignable(ctx, body.assignedUserId());
    }
    var updated =
        leads.updateCrm(
            orgId,
            leadId,
            body.stage(),
            body.assignedUserId(),
            body.propertyId(),
            body.notes(),
            body.nextFollowUp());
    if (body.stage() != null && !body.stage().equals(existing.stage())) {
      leads.addActivity(
          orgId,
          leadId,
          userId,
          "stage_change",
          "Stage " + existing.stage() + " → " + body.stage());
      metaFeedback.stageChanged(orgId, updated, body.stage());
    }
    if (body.assignedUserId() != null
        && !body.assignedUserId().equals(String.valueOf(existing.assignedUserId()))) {
      leads.addActivity(orgId, leadId, userId, "assign", "Assigned to " + body.assignedUserId());
    }
    users.audit(orgId, userId, "crm.update", leadId);
    return Map.of("item", authz.presentLead(ctx, updated));
  }

  @PostMapping("/api/v1/orgs/{orgId}/leads/{leadId}/activities")
  public Map<String, Object> addActivity(
      @PathVariable String orgId,
      @PathVariable String leadId,
      @RequestBody ActivityRequest body) {
    AccessContext ctx = authz.requirePermission(orgId, "leads.add_notes");
    String userId = ctx.userId();
    authz.requireLeadAccess(orgId, leadId);
    leads
        .findLead(orgId, leadId)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Lead not found"));
    leads.addActivity(orgId, leadId, userId, body.activityType(), body.body());
    return Map.of("items", leads.listActivities(orgId, leadId));
  }

  @GetMapping("/api/v1/orgs/{orgId}/leads/{leadId}/shares")
  public Map<String, Object> listShares(@PathVariable String orgId, @PathVariable String leadId) {
    authz.requireAnyPermission(orgId, "leads.assign", "leads.reassign");
    authz.requireLeadAccess(orgId, leadId);
    leads
        .findLead(orgId, leadId)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Lead not found"));
    return Map.of("items", shares.list(orgId, leadId));
  }

  @PostMapping("/api/v1/orgs/{orgId}/leads/{leadId}/shares")
  public Map<String, Object> shareLead(
      @PathVariable String orgId, @PathVariable String leadId, @RequestBody ShareRequest body) {
    AccessContext ctx = authz.requireAnyPermission(orgId, "leads.assign", "leads.reassign");
    authz.requireLeadAccess(orgId, leadId);
    leads
        .findLead(orgId, leadId)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Lead not found"));
    boolean hasUser = body.userId() != null && !body.userId().isBlank();
    boolean hasTeam = body.teamId() != null && !body.teamId().isBlank();
    if (hasUser == hasTeam) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "Share with either a user or a team");
    }
    String id;
    if (hasUser) {
      if (!users.isMember(orgId, body.userId())) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Share target must be an org member");
      }
      id = shares.shareWithUser(orgId, leadId, body.userId(), ctx.userId());
      rbac.audit(orgId, ctx.userId(), "leads.share", "lead", leadId, "user:" + body.userId());
    } else {
      boolean teamExists =
          rbac.listTeams(orgId).stream().anyMatch(t -> body.teamId().equals(String.valueOf(t.get("id"))));
      if (!teamExists) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Share target team was not found");
      }
      id = shares.shareWithTeam(orgId, leadId, body.teamId(), ctx.userId());
      rbac.audit(orgId, ctx.userId(), "leads.share", "lead", leadId, "team:" + body.teamId());
    }
    authz.invalidateOrg(orgId);
    return Map.of("id", id, "items", shares.list(orgId, leadId));
  }

  @DeleteMapping("/api/v1/orgs/{orgId}/leads/{leadId}/shares/{shareId}")
  public Map<String, Object> unshareLead(
      @PathVariable String orgId, @PathVariable String leadId, @PathVariable String shareId) {
    AccessContext ctx = authz.requireAnyPermission(orgId, "leads.assign", "leads.reassign");
    authz.requireLeadAccess(orgId, leadId);
    if (!shares.delete(orgId, leadId, shareId)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Share not found");
    }
    rbac.audit(orgId, ctx.userId(), "leads.unshare", "lead", leadId, shareId);
    authz.invalidateOrg(orgId);
    return Map.of("ok", true, "items", shares.list(orgId, leadId));
  }
}
