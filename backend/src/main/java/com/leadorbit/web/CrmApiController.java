package com.leadorbit.web;

import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.UserStore;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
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

  private final OrgAccessService access;
  private final LeadStore leads;
  private final UserStore users;

  public CrmApiController(OrgAccessService access, LeadStore leads, UserStore users) {
    this.access = access;
    this.leads = leads;
    this.users = users;
  }

  @GetMapping("/api/v1/orgs/{orgId}/crm/pipeline")
  public Map<String, Object> pipeline(@PathVariable String orgId) {
    access.requireMembership(orgId);
    return Map.of("counts", leads.pipelineCounts(orgId), "items", leads.listLeads(orgId));
  }

  @GetMapping("/api/v1/orgs/{orgId}/leads/{leadId}")
  public Map<String, Object> getLead(@PathVariable String orgId, @PathVariable String leadId) {
    access.requireMembership(orgId);
    var lead =
        leads
            .findLead(orgId, leadId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Lead not found"));
    return Map.of("item", lead, "activities", leads.listActivities(orgId, leadId));
  }

  @PutMapping("/api/v1/orgs/{orgId}/leads/{leadId}")
  public Map<String, Object> updateLead(
      @PathVariable String orgId,
      @PathVariable String leadId,
      @RequestBody CrmUpdateRequest body) {
    String userId = access.requireMembership(orgId);
    var existing =
        leads
            .findLead(orgId, leadId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Lead not found"));
    if (body.stage() != null && !STAGES.contains(body.stage())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid stage");
    }
    if (body.assignedUserId() != null && !body.assignedUserId().isBlank()) {
      access.requireRole(orgId, "owner", "admin", "manager");
      if (!users.isMember(orgId, body.assignedUserId())) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Assignee must be an org member");
      }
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
    }
    if (body.assignedUserId() != null
        && !body.assignedUserId().equals(String.valueOf(existing.assignedUserId()))) {
      leads.addActivity(orgId, leadId, userId, "assign", "Assigned to " + body.assignedUserId());
    }
    users.audit(orgId, userId, "crm.update", leadId);
    return Map.of("item", updated);
  }

  @PostMapping("/api/v1/orgs/{orgId}/leads/{leadId}/activities")
  public Map<String, Object> addActivity(
      @PathVariable String orgId,
      @PathVariable String leadId,
      @RequestBody ActivityRequest body) {
    String userId = access.requireMembership(orgId);
    leads
        .findLead(orgId, leadId)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Lead not found"));
    leads.addActivity(orgId, leadId, userId, body.activityType(), body.body());
    return Map.of("items", leads.listActivities(orgId, leadId));
  }
}
