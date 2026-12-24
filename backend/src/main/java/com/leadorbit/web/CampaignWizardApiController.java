package com.leadorbit.web;

import com.leadorbit.campaign.AdRules;
import com.leadorbit.campaign.CampaignWizardService;
import com.leadorbit.meta.MetaLaunchProblem;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.CampaignDraftStore;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CampaignWizardApiController {

  private final OrgAccessService access;
  private final com.leadorbit.security.AuthorizationService authz;
  private final CampaignWizardService wizard;
  private final CampaignDraftStore drafts;

  public CampaignWizardApiController(
      OrgAccessService access,
      com.leadorbit.security.AuthorizationService authz,
      CampaignWizardService wizard,
      CampaignDraftStore drafts) {
    this.access = access;
    this.authz = authz;
    this.wizard = wizard;
    this.drafts = drafts;
  }

  @PostMapping("/api/v1/orgs/{orgId}/campaign-wizard/pack")
  public Map<String, Object> pack(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) {
    authz.requireAuthenticatedPermission(orgId, "ads.create");
    Map<String, Object> brief = briefFrom(body);
    return Map.of("pack", wizard.buildPack(brief), "brief", brief);
  }

  @PostMapping("/api/v1/orgs/{orgId}/campaign-wizard/draft")
  public Map<String, Object> draft(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) throws Exception {
    authz.requireAuthenticatedPermission(orgId, "ads.create");
    Map<String, Object> brief = briefFrom(body);
    Map<String, Object> pack = wizard.buildPack(brief);
    return wizard.saveDraft(orgId, brief, pack);
  }

  @PostMapping("/api/v1/orgs/{orgId}/campaign-wizard/launch")
  public ResponseEntity<Map<String, Object>> launch(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) throws Exception {
    // Any signed-in org member can publish PAUSED ads after connecting their Meta Ad Account.
    String userId = authz.requireAuthenticatedPermission(orgId, "ads.create").userId();
    Map<String, Object> brief = briefFrom(body);
    String variantId = String.valueOf(body.getOrDefault("variantId", "A"));
    boolean approve = Boolean.parseBoolean(String.valueOf(body.getOrDefault("approve", "true")));
    boolean approvePolygonConversion =
        Boolean.TRUE.equals(body.get("approvePolygonConversion"))
            || Boolean.TRUE.equals(brief.get("approvePolygonConversion"));
    @SuppressWarnings("unchecked")
    Map<String, Object> creative =
        body.get("creative") instanceof Map<?, ?> c ? (Map<String, Object>) c : null;
    // Phrases Meta rejects for housing ads (guaranteed returns, discrimination, ...) never reach Meta.
    List<AdRules.Hit> blocked = AdRules.blocking(AdRules.briefTexts(brief));
    if (approve && !blocked.isEmpty()) {
      throw new MetaLaunchProblem(AdRules.message(blocked), "ad_rules", "", null);
    }
    Map<String, Object> result;
    try {
      result = wizard.launch(orgId, brief, variantId, approve, approvePolygonConversion, creative);
    } catch (IllegalStateException e) {
      // Plain-language message + which step fixes it; raw Meta codes kept as "technical".
      throw MetaLaunchProblem.from(e);
    }
    // Launch throws on failure, so reaching here with approve=true means the campaign exists.
    // Close the source draft so it can't be resumed and launched a second time.
    String draftId = body.get("draftId") == null ? "" : String.valueOf(body.get("draftId")).trim();
    if (approve && !draftId.isEmpty()) {
      boolean closed =
          drafts.close(orgId, userId, draftId, CampaignDraftStore.STATUS_LAUNCHED);
      Map<String, Object> out = new LinkedHashMap<>(result);
      out.put("draftId", draftId);
      out.put("draftClosed", closed);
      return ResponseEntity.ok(out);
    }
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
    brief.remove("draftId");
    brief.remove("creative");
    return brief;
  }
}
