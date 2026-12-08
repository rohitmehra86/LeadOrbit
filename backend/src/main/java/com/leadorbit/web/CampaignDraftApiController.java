package com.leadorbit.web;

import com.leadorbit.campaign.AudienceGeoValidator;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.security.OrgAccessService.OrgAccess;
import com.leadorbit.store.CampaignDraftStore;
import com.leadorbit.store.CampaignDraftStore.CampaignDraft;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/orgs/{orgId}/campaign-drafts")
public class CampaignDraftApiController {

  static final int MAX_OPEN_DRAFTS = 50;

  /** Clients may mint draft ids up front (avoids duplicate drafts from racing saves). */
  private static final Pattern UUID_PATTERN =
      Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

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

  /** Lightweight list of open drafts (no brief / audience payloads) for the drafts picker. */
  @GetMapping
  public Map<String, Object> list(@PathVariable String orgId, HttpServletRequest request) {
    OrgAccess oa = requireMember(orgId, request);
    List<Map<String, Object>> items =
        drafts.listOpen(oa.orgId(), oa.userId(), MAX_OPEN_DRAFTS).stream()
            .map(this::toSummary)
            .toList();
    return Map.of("items", items);
  }

  /** Soft-deletes an open draft (status → discarded). Launched drafts cannot be discarded. */
  @DeleteMapping("/{id}")
  public Map<String, Object> discard(
      @PathVariable String orgId, @PathVariable String id, HttpServletRequest request) {
    OrgAccess oa = requireMember(orgId, request);
    CampaignDraft d =
        drafts
            .find(oa.orgId(), oa.userId(), id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Draft not found"));
    if (!CampaignDraftStore.STATUS_DRAFT.equals(d.status())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Draft is already " + d.status());
    }
    drafts.close(oa.orgId(), oa.userId(), id, CampaignDraftStore.STATUS_DISCARDED);
    return Map.of("id", id, "status", CampaignDraftStore.STATUS_DISCARDED);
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
    String id = str(body, "id", null);
    if (id != null && !UUID_PATTERN.matcher(id).matches()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Draft id must be a UUID");
    }
    CampaignDraft d;
    try {
      d =
        drafts.upsert(
            oa.orgId(),
            oa.userId(),
            id,
            str(body, "propertyId", null),
            str(body, "title", "Untitled campaign"),
            intVal(body, "step", 1),
            str(body, "briefJson", "{}"),
            audienceJson,
            str(body, "creativeJson", "{}"));
    } catch (CampaignDraftStore.DraftClosedException e) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
    }
    return toMap(d);
  }

  private Map<String, Object> toSummary(CampaignDraft d) {
    return Map.of(
        "id", d.id(),
        "propertyId", d.propertyId() == null ? "" : d.propertyId(),
        "title", d.title() == null || d.title().isBlank() ? "Untitled campaign" : d.title(),
        "step", d.step(),
        "status", d.status(),
        "updatedAt", d.updatedAt().toString());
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
