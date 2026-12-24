package com.leadorbit.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.campaign.AudienceGeoValidator;
import com.leadorbit.media.CreativeMediaService;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.security.OrgAccessService.OrgAccess;
import com.leadorbit.store.CampaignDraftStore;
import com.leadorbit.store.CampaignDraftStore.CampaignDraft;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
  static final int THUMBNAIL_URL_TTL_SECONDS = 3600;

  /** Clients may mint draft ids up front (avoids duplicate drafts from racing saves). */
  private static final Pattern UUID_PATTERN =
      Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

  private final OrgAccessService access;
  private final com.leadorbit.security.AuthorizationService authz;
  private final CampaignDraftStore drafts;
  private final AudienceGeoValidator audienceGeoValidator;
  private final CreativeMediaService media;
  private final ObjectMapper mapper;

  public CampaignDraftApiController(
      OrgAccessService access,
      com.leadorbit.security.AuthorizationService authz,
      CampaignDraftStore drafts,
      AudienceGeoValidator audienceGeoValidator,
      CreativeMediaService media,
      ObjectMapper mapper) {
    this.access = access;
    this.authz = authz;
    this.drafts = drafts;
    this.audienceGeoValidator = audienceGeoValidator;
    this.media = media;
    this.mapper = mapper;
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
    List<CampaignDraft> open = drafts.listOpen(oa.orgId(), oa.userId(), MAX_OPEN_DRAFTS);
    List<DraftCard> cards = open.stream().map(this::cardOf).toList();
    // One batch signing call for every thumbnail (photo itself, or a video's cover frame).
    Map<String, String> urls = Map.of();
    try {
      urls =
          media.signedUrls(
              oa.orgId(),
              cards.stream().map(DraftCard::thumbnailId).filter(s -> !s.isEmpty()).toList(),
              THUMBNAIL_URL_TTL_SECONDS);
    } catch (RuntimeException e) {
      // Thumbnails are cosmetic; the list must still load.
    }
    List<Map<String, Object>> items = new ArrayList<>();
    for (int i = 0; i < open.size(); i++) {
      items.add(toSummary(open.get(i), cards.get(i), urls));
    }
    return Map.of("items", items);
  }

  /** What a drafts-list card needs from a draft's JSON blobs. */
  record DraftCard(String subtitle, String mediaKind, String thumbnailId) {}

  private DraftCard cardOf(CampaignDraft d) {
    String subtitle = "";
    String kind = "";
    String thumb = "";
    try {
      subtitle = mapper.readTree(nz(d.briefJson(), "{}")).path("project").asText("").trim();
    } catch (Exception ignored) {
      // Older or hand-edited drafts: no subtitle.
    }
    try {
      JsonNode m = mapper.readTree(nz(d.creativeJson(), "{}")).path("creative").path("media");
      kind = m.path("kind").asText("");
      thumb = "video".equals(kind) ? m.path("thumbnailId").asText("") : m.path("mediaId").asText("");
      if (!"image".equals(kind) && !"video".equals(kind)) {
        kind = "";
        thumb = "";
      }
    } catch (Exception ignored) {
      // No creative yet.
    }
    return new DraftCard(subtitle, kind, thumb);
  }

  private static String nz(String s, String fallback) {
    return s == null || s.isBlank() ? fallback : s;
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

  private Map<String, Object> toSummary(CampaignDraft d, DraftCard c, Map<String, String> urls) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("id", d.id());
    out.put("propertyId", d.propertyId() == null ? "" : d.propertyId());
    out.put("title", d.title() == null || d.title().isBlank() ? "Untitled campaign" : d.title());
    out.put("subtitle", c.subtitle());
    out.put("step", d.step());
    out.put("status", d.status());
    out.put("updatedAt", d.updatedAt().toString());
    out.put("mediaKind", c.mediaKind());
    out.put("thumbnailUrl", urls.getOrDefault(c.thumbnailId(), ""));
    return out;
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
    authz.requirePermission(orgId, "ads.create");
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
