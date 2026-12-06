package com.leadorbit.web;

import com.leadorbit.crm.LeadIntelligenceService;
import com.leadorbit.security.OrgAccessService;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/orgs/{orgId}/leads")
public class LeadIntelligenceApiController {

  private final OrgAccessService access;
  private final LeadIntelligenceService intelligence;

  public LeadIntelligenceApiController(
      OrgAccessService access, LeadIntelligenceService intelligence) {
    this.access = access;
    this.intelligence = intelligence;
  }

  @PostMapping("/{leadId}/score")
  public Map<String, Object> score(
      @PathVariable String orgId,
      @PathVariable String leadId,
      @RequestBody(required = false) Map<String, Object> body)
      throws Exception {
    String userId = access.requireMembership(orgId);
    boolean useAi = body == null || !Boolean.FALSE.equals(body.get("useAi"));
    return intelligence.scoreLead(orgId, userId, leadId, useAi);
  }

  @PostMapping("/{leadId}/score/override")
  public Map<String, Object> override(
      @PathVariable String orgId,
      @PathVariable String leadId,
      @RequestBody Map<String, Object> body) {
    access.requireMembership(orgId);
    return intelligence.applyHumanOverride(
        orgId,
        leadId,
        String.valueOf(body.getOrDefault("segment", "warm")),
        String.valueOf(body.getOrDefault("feedback", "")));
  }

  @GetMapping("/score-config")
  public Map<String, Object> getConfig(@PathVariable String orgId) {
    access.requireMembership(orgId);
    return intelligence.scoreConfig(orgId);
  }

  @PutMapping("/score-config")
  public Map<String, Object> putConfig(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) {
    access.requireMinRole(orgId, com.leadorbit.security.OrgRole.ADMIN);
    int hot = body.get("hotThreshold") instanceof Number n ? n.intValue() : 75;
    int warm = body.get("warmThreshold") instanceof Number n ? n.intValue() : 45;
    boolean enableAi = !Boolean.FALSE.equals(body.get("enableAi"));
    return intelligence.updateConfig(orgId, hot, warm, enableAi);
  }
}
