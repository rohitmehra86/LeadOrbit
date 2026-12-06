package com.leadorbit.web;

import com.leadorbit.campaign.AudienceGeoValidator;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.security.OrgAccessService.OrgAccess;
import com.leadorbit.store.CampaignDraftStore;
import com.leadorbit.store.CampaignDraftStore.CampaignDraft;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/orgs/{orgId}/campaign-drafts")
public class CampaignDraftApiController {

  private final OrgAccessService access;
  private final CampaignDraftStore drafts;
  private final AudienceGeoValidator audienceGeoValidator;

  public CampaignDraftApiController(
      OrgAccessService access, CampaignDraftStore drafts, AudienceGeoValidator audienceGeoValidator) {
    this.access = access;
    this.drafts = drafts;
    this.audienceGeoValidator = audienceGeoValidator;
  }

  @GetMapping("/latest")
  public Map<String, Object> latest(@PathVariable String orgId, HttpServletRequest request) {
    OrgAccess oa = requireMember(orgId, request);
    return drafts
        .latest(oa.orgId(), oa.userId())
        .map(this::toMap)
        .orElse(Map.of("id", "", "empty", true));
  }

  @GetMapping("/{id}")
  public Map<String, Object> get(
      @PathVariable String orgId, @PathVariable String id, HttpServletRequest request) {
    OrgAccess oa = requireMember(orgId, request);
    return drafts
        .find(oa.orgId(), oa.userId(), id)
        .map(this::toMap)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Draft not found"));
  }

  @PutMapping
  public Map<String, Object> save(
      @PathVariable String orgId, @RequestBody Map<String, Object> body, HttpServletRequest request) {
    OrgAccess oa = requireMember(orgId, request);
    String audienceJson =
        str(body, "audienceJson", "{\"type\":\"FeatureCollection\",\"features\":[]}");
    audienceGeoValidator.validateOrThrow(audienceJson);
    CampaignDraft d =
        drafts.upsert(
            oa.orgId(),
            oa.userId(),
            str(body, "id", null),
            str(body, "propertyId", null),
            str(body, "title", "Untitled campaign"),
            intVal(body, "step", 1),
            str(body, "briefJson", "{}"),
            audienceJson,
            str(body, "creativeJson", "{}"));
    return toMap(d);
  }

  private Map<String, Object> toMap(CampaignDraft d) {
    return Map.of(
        "id", d.id(),
        "propertyId", d.propertyId() == null ? "" : d.propertyId(),
        "title", d.title() == null ? "" : d.title(),
        "step", d.step(),
        "briefJson", d.briefJson(),
        "audienceJson", d.audienceJson(),
        "creativeJson", d.creativeJson(),
        "status", d.status(),
        "updatedAt", d.updatedAt().toString(),
        "empty", false);
  }

  private OrgAccess requireMember(String orgId, HttpServletRequest request) {
    return access.requireOrgAccess(orgId);
  }

  private static String str(Map<String, Object> body, String key, String fallback) {
    Object v = body.get(key);
    if (v == null) return fallback;
    String s = String.valueOf(v).trim();
    return s.isEmpty() ? fallback : s;
  }

  private static int intVal(Map<String, Object> body, String key, int fallback) {
    Object v = body.get(key);
    if (v instanceof Number n) return n.intValue();
    if (v == null) return fallback;
    try {
      return Integer.parseInt(String.valueOf(v));
    } catch (NumberFormatException e) {
      return fallback;
    }
  }
}
