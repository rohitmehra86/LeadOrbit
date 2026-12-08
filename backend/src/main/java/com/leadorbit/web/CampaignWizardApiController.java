package com.leadorbit.web;

import com.leadorbit.campaign.CampaignWizardService;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.security.OrgRole;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CampaignWizardApiController {

  private final OrgAccessService access;
  private final CampaignWizardService wizard;

  public CampaignWizardApiController(OrgAccessService access, CampaignWizardService wizard) {
    this.access = access;
    this.wizard = wizard;
  }

  @PostMapping("/api/v1/orgs/{orgId}/campaign-wizard/pack")
  public Map<String, Object> pack(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) {
    access.requireAuthenticatedMinRole(orgId, OrgRole.AGENT);
    Map<String, Object> brief = briefFrom(body);
    return Map.of("pack", wizard.buildPack(brief), "brief", brief);
  }

  @PostMapping("/api/v1/orgs/{orgId}/campaign-wizard/draft")
  public Map<String, Object> draft(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) throws Exception {
    access.requireAuthenticatedMinRole(orgId, OrgRole.AGENT);
    Map<String, Object> brief = briefFrom(body);
    Map<String, Object> pack = wizard.buildPack(brief);
    return wizard.saveDraft(orgId, brief, pack);
  }

  @PostMapping("/api/v1/orgs/{orgId}/campaign-wizard/launch")
  public ResponseEntity<Map<String, Object>> launch(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) throws Exception {
    // Any signed-in org member can publish PAUSED ads after connecting their Meta Ad Account.
    access.requireAuthenticatedMinRole(orgId, OrgRole.AGENT);
    Map<String, Object> brief = briefFrom(body);
    String variantId = String.valueOf(body.getOrDefault("variantId", "A"));
    boolean approve = Boolean.parseBoolean(String.valueOf(body.getOrDefault("approve", "true")));
    boolean approvePolygonConversion =
        Boolean.TRUE.equals(body.get("approvePolygonConversion"))
            || Boolean.TRUE.equals(brief.get("approvePolygonConversion"));
    Map<String, Object> result =
        wizard.launch(orgId, brief, variantId, approve, approvePolygonConversion);
    return ResponseEntity.ok(result);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> briefFrom(Map<String, Object> body) {
    Object nested = body.get("brief");
    if (nested instanceof Map<?, ?> m) {
      return new LinkedHashMap<>((Map<String, Object>) m);
    }
    Map<String, Object> brief = new LinkedHashMap<>(body);
    brief.remove("variantId");
    brief.remove("approve");
    brief.remove("approvePolygonConversion");
    brief.remove("action");
    return brief;
  }
}
