package com.leadorbit.web;

import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.LeadStore;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CampaignApiController {

  private final OrgAccessService access;
  private final LeadStore leads;

  public CampaignApiController(OrgAccessService access, LeadStore leads) {
    this.access = access;
    this.leads = leads;
  }

  @GetMapping("/api/v1/orgs/{orgId}/campaigns")
  public Map<String, Object> list(@PathVariable String orgId) {
    access.requireMembership(orgId);
    return Map.of("items", leads.listLaunchPlans(orgId));
  }
}
