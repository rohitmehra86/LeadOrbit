package com.leadorbit.web;

import com.leadorbit.campaign.AdRules;
import com.leadorbit.meta.CampaignOverviewService;
import com.leadorbit.meta.MetaCampaignEditService;
import com.leadorbit.meta.MetaPerformanceService;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.security.OrgRole;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.UserStore;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CampaignApiController {

  private final OrgAccessService access;
  private final LeadStore leads;
  private final MetaCampaignEditService edits;
  private final UserStore users;
  private final CampaignOverviewService overview;
  private final MetaPerformanceService performance;

  public CampaignApiController(
      OrgAccessService access,
      LeadStore leads,
      MetaCampaignEditService edits,
      UserStore users,
      CampaignOverviewService overview,
      MetaPerformanceService performance) {
    this.access = access;
    this.leads = leads;
    this.edits = edits;
    this.users = users;
    this.overview = overview;
    this.performance = performance;
  }

  @GetMapping("/api/v1/orgs/{orgId}/campaigns")
  public Map<String, Object> list(@PathVariable String orgId) {
    access.requireMembership(orgId);
    return Map.of("items", leads.listLaunchPlans(orgId));
  }

  /** Live phase, review, thumbnail, placements, schedule, spend and leads for every campaign. */
  @GetMapping("/api/v1/orgs/{orgId}/campaigns/overview")
  public Map<String, Object> overview(@PathVariable String orgId) {
    access.requireMembership(orgId);
    return overview.overview(orgId);
  }

  /** Live status, Meta review result, budget and copy of one published campaign. */
  @GetMapping("/api/v1/orgs/{orgId}/campaigns/{metaCampaignId}")
  public Map<String, Object> detail(@PathVariable String orgId, @PathVariable String metaCampaignId) {
    access.requireMembership(orgId);
    return Map.of("item", edits.details(orgId, metaCampaignId));
  }

  /** Results, money spent, budget left and ad account payment health for one campaign. */
  @GetMapping("/api/v1/orgs/{orgId}/campaigns/{metaCampaignId}/performance")
  public Map<String, Object> performance(@PathVariable String orgId, @PathVariable String metaCampaignId) {
    access.requireMembership(orgId);
    return performance.performance(orgId, metaCampaignId.trim());
  }

  /** Edits name, budget, schedule, audience areas, age and ad copy on Meta. Budget/schedule: manager+. */
  @PutMapping("/api/v1/orgs/{orgId}/campaigns/{metaCampaignId}")
  public Map<String, Object> update(
      @PathVariable String orgId,
      @PathVariable String metaCampaignId,
      @RequestBody Map<String, Object> body)
      throws Exception {
    MetaCampaignEditService.Edit edit = MetaCampaignEditService.parseEdit(body);
    String userId =
        edit.touchesSpend()
            ? access.requireAuthenticatedMinRole(orgId, OrgRole.MANAGER)
            : access.requireAuthenticatedMinRole(orgId, OrgRole.AGENT);
    Map<String, String> texts = new LinkedHashMap<>();
    texts.put("Ad text", edit.primaryText());
    texts.put("Headline", edit.headline());
    texts.put("Description", edit.description());
    List<AdRules.Hit> blocked = AdRules.blocking(texts);
    if (!blocked.isEmpty()) throw new IllegalArgumentException(AdRules.message(blocked));
    Map<String, Object> result = edits.update(orgId, metaCampaignId, edit);
    users.audit(orgId, userId, "meta.campaign.edit", metaCampaignId + ":" + result.get("changed"));
    return result;
  }
}
