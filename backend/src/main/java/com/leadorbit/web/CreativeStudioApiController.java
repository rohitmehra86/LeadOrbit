package com.leadorbit.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.leadorbit.ai.AiConfigResolver;
import com.leadorbit.ai.GeminiVideoClient;
import com.leadorbit.ai.HeyGenClient;
import com.leadorbit.ai.ProviderAiGateway;
import com.leadorbit.ai.StudioJobErrorKind;
import com.leadorbit.ai.VideoJobCheckpoint;
import com.leadorbit.ai.VideoPipelinePhase;
import com.leadorbit.billing.QuotaService;
import com.leadorbit.media.CreativeMediaService;
import com.leadorbit.media.FfmpegVideoComposer;
import com.leadorbit.media.StudioWizardBridge;
import com.leadorbit.media.SupabaseStorageService;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.AiCreatorStore;
import com.leadorbit.store.AiJobStore;
import com.leadorbit.store.AiUsageStore;
import com.leadorbit.store.CreativeAssetStore;
import com.leadorbit.store.CreativeAssetStore.Asset;
import com.leadorbit.store.UserStore;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/orgs/{orgId}/creative-studio")
public class CreativeStudioApiController {

  private static final Logger log = LoggerFactory.getLogger(CreativeStudioApiController.class);
  private static final int ASSET_PREVIEW_TTL_SECONDS = 3600;

  private final OrgAccessService access;
  private final com.leadorbit.security.AuthorizationService authz;
  private final AiConfigResolver aiConfig;
  private final ProviderAiGateway gateway;
  private final GeminiVideoClient geminiVideo;
  private final HeyGenClient heygen;
  private final FfmpegVideoComposer ffmpeg;
  private final CreativeAssetStore assets;
  private final AiCreatorStore creators;
  private final AiJobStore jobs;
  private final AiUsageStore usage;
  private final QuotaService quotas;
  private final UserStore users;
  private final StudioWizardBridge wizardBridge;
  private final SupabaseStorageService storage;
  private final ObjectMapper mapper;

  public CreativeStudioApiController(
      OrgAccessService access,
      com.leadorbit.security.AuthorizationService authz,
      AiConfigResolver aiConfig,
      ProviderAiGateway gateway,
      GeminiVideoClient geminiVideo,
      HeyGenClient heygen,
      FfmpegVideoComposer ffmpeg,
      CreativeAssetStore assets,
      AiCreatorStore creators,
      AiJobStore jobs,
      AiUsageStore usage,
      QuotaService quotas,
      UserStore users,
      StudioWizardBridge wizardBridge,
      SupabaseStorageService storage,
      ObjectMapper mapper) {
    this.access = access;
    this.authz = authz;
    this.aiConfig = aiConfig;
    this.gateway = gateway;
    this.geminiVideo = geminiVideo;
    this.heygen = heygen;
    this.ffmpeg = ffmpeg;
    this.assets = assets;
    this.creators = creators;
    this.jobs = jobs;
    this.usage = usage;
    this.quotas = quotas;
    this.users = users;
    this.wizardBridge = wizardBridge;
    this.storage = storage;
    this.mapper = mapper;
  }

  @GetMapping("/overview")
  public Map<String, Object> overview(@PathVariable String orgId) {
    String userId = access.requireMembership(orgId);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put(
        "recentAssets",
        assets.list(orgId, 8).stream().map(this::withFreshDisplayUrls).toList());
    out.put(
        "pendingApprovals",
        assets.listFiltered(orgId, null, null, null, "draft", 8).stream()
            .map(this::withFreshDisplayUrls)
            .toList());
    out.put("recentJobs", jobs.listForOrg(orgId, 8).stream().map(this::toJobMap).toList());
    out.put("creators", creators.list(orgId, 8));
    Map<String, Object> providers = new LinkedHashMap<>();
    providers.put("openaiConfigured", aiConfig.hasAnyConfiguration(orgId, userId));
    providers.put("geminiVideoConfigured", geminiVideo.configured());
    providers.put("geminiVideoModel", geminiVideo.model());
    providers.put("heygenConfigured", heygen.configured());
    providers.put("ffmpegConfigured", ffmpeg.available());
    out.put("providers", providers);
    out.put("usage", usage.orgReport(orgId));
    return out;
  }

  @GetMapping("/assets")
  public Map<String, Object> listAssets(
      @PathVariable String orgId,
      @RequestParam(required = false) String mediaKind,
      @RequestParam(required = false) String propertyId,
      @RequestParam(required = false) String campaignId,
      @RequestParam(required = false) String status) {
    access.requireMembership(orgId);
    return Map.of(
        "items",
        assets.listFiltered(orgId, mediaKind, propertyId, campaignId, status, 50).stream()
            .map(this::withFreshDisplayUrls)
            .toList());
  }

  @PostMapping("/copy")
  public Map<String, Object> generateCopy(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) throws Exception {
    String userId = access.requireMembership(orgId);
    quotas.assertCanUseAi(orgId);
    usage.assertWithinLimits(orgId);
    if (!aiConfig.hasAnyConfiguration(orgId, userId)) {
      throw new ResponseStatusException(HttpStatus.FAILED_DEPENDENCY, "AI_CONFIGURATION_REQUIRED");
    }
    String property = str(body, "propertyName", "Property");
    String location = str(body, "location", "");
    String tone = str(body, "tone", "professional");
    String placement = str(body, "placement", "facebook_feed");
    String facts = str(body, "verifiedFacts", "");
    int variations = Math.min(5, Math.max(3, intVal(body.get("variations"), 4)));
    String provider = str(body, "provider", "openai");
    String model = str(body, "model", "");

    String system =
        """
        You write Meta-compliant real estate advertising copy for LeadOrbit.
        Never invent amenities, views, approvals, RERA numbers, prices or facts.
        Only use verified facts provided by the user. Output JSON only.
        """;
    String userPrompt =
        """
        Create %d advertising concepts for "%s" in %s.
        Tone: %s. Placement: %s.
        Verified facts (do not invent beyond these): %s
        Return JSON:
        {"items":[{"concept":"...","primaryText":"...","headline":"...","description":"...","callToAction":"LEARN_MORE|SIGN_UP|GET_QUOTE"}]}
        """
            .formatted(variations, property, location, tone, placement, facts.isBlank() ? "(none)" : facts);

    var outcome = gateway.chatJson(orgId, userId, provider, model, system, userPrompt);
    List<Map<String, Object>> items = gateway.parseCreativeItems(outcome.content());
    for (Map<String, Object> item : items) {
      item.put("placement", placement);
      item.put("source", outcome.provider());
    }
    usage.recordExtended(
        orgId,
        userId,
        "creative_copy",
        outcome.provider(),
        outcome.model(),
        outcome.promptTokens(),
        outcome.completionTokens(),
        0,
        str(body, "campaignId", null),
        true,
        property,
        estimateTextCost(outcome.promptTokens(), outcome.completionTokens()));
    return Map.of(
        "items",
        items,
        "provider",
        outcome.provider(),
        "model",
        outcome.model(),
        "note",
        "Generated with customer-configured " + outcome.provider());
  }

  @PostMapping("/copy/refine")
  public Map<String, Object> refineCopy(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) throws Exception {
    String userId = access.requireMembership(orgId);
    quotas.assertCanUseAi(orgId);
    usage.assertWithinLimits(orgId);
    if (!aiConfig.hasAnyConfiguration(orgId, userId)) {
      throw new ResponseStatusException(HttpStatus.FAILED_DEPENDENCY, "AI_CONFIGURATION_REQUIRED");
    }
    String instruction = str(body, "instruction", "");
    if (instruction.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "instruction is required");
    }
    String provider = str(body, "provider", "openai");
    String model = str(body, "model", "");
    String verifiedFacts = str(body, "verifiedFacts", "");
    String system =
        """
        You refine Meta ad copy for real estate. Never invent amenities, prices, RERA, views or facts.
        Only use verified facts. Apply the user's instruction. Output JSON only.
        """;
    String userPrompt =
        """
        Instruction: %s
        Current headline: %s
        Current primaryText: %s
        Current description: %s
        Current CTA: %s
        Verified facts: %s
        Return JSON: {"headline":"...","primaryText":"...","description":"...","callToAction":"LEARN_MORE|SIGN_UP|GET_QUOTE","changeSummary":"..."}
        """
            .formatted(
                instruction,
                str(body, "headline", ""),
                str(body, "primaryText", ""),
                str(body, "description", ""),
                str(body, "callToAction", "LEARN_MORE"),
                verifiedFacts.isBlank() ? "(none)" : verifiedFacts);
    var outcome = gateway.chatJson(orgId, userId, provider, model, system, userPrompt);
    @SuppressWarnings("unchecked")
    Map<String, Object> refined =
        mapper.readValue(outcome.content(), Map.class);
    usage.recordExtended(
        orgId,
        userId,
        "creative_refine",
        outcome.provider(),
        outcome.model(),
        outcome.promptTokens(),
        outcome.completionTokens(),
        0,
        str(body, "campaignId", null),
        true,
        instruction,
        estimateTextCost(outcome.promptTokens(), outcome.completionTokens()));
    return Map.of(
        "item",
        refined,
        "provider",
        outcome.provider(),
        "model",
        outcome.model(),
        "predictionNote",
        "AI refinement — review before publishing; facts must match the property record.");
  }

  @PostMapping("/assets")
  public Asset saveAsset(@PathVariable String orgId, @RequestBody Map<String, Object> body) {
    String userId = access.requireMembership(orgId);
    return assets.create(
        orgId,
        userId,
        str(body, "campaignId", null),
        str(body, "propertyId", null),
        str(body, "name", "Creative"),
        str(body, "placement", "facebook_feed"),
        str(body, "primaryText", ""),
        str(body, "headline", ""),
        str(body, "description", ""),
        str(body, "callToAction", "LEARN_MORE"),
        str(body, "imageUrl", null),
        str(body, "imageStoragePath", null),
        str(body, "source", "studio"));
  }

  @PostMapping("/assets/{id}/versions")
  public Asset newVersion(
      @PathVariable String orgId, @PathVariable String id, @RequestBody Map<String, Object> body) {
    String userId = access.requireMembership(orgId);
    assets
        .find(orgId, id)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Asset not found"));
    return assets.updateFields(
        orgId,
        id,
        userId,
        str(body, "primaryText", ""),
        str(body, "headline", ""),
        str(body, "description", ""),
        str(body, "callToAction", "LEARN_MORE"),
        str(body, "imageUrl", null),
        str(body, "imageStoragePath", null),
        str(body, "placement", null));
  }

  @GetMapping("/assets/{id}/versions")
  public Map<String, Object> listVersions(@PathVariable String orgId, @PathVariable String id) {
    access.requireMembership(orgId);
    return Map.of("items", assets.versions(orgId, id));
  }

  @PostMapping("/assets/{id}/restore/{versionId}")
  public Asset restore(
      @PathVariable String orgId, @PathVariable String id, @PathVariable String versionId) {
    String userId = authz.requirePermission(orgId, "ads.manage_creatives").userId();
    return assets.restoreVersion(orgId, id, versionId, userId);
  }

  @PostMapping("/assets/{id}/approve")
  public Asset approve(@PathVariable String orgId, @PathVariable String id) {
    String userId = authz.requirePermission(orgId, "ads.manage_creatives").userId();
    Asset approved = assets.approve(orgId, id);
    users.audit(orgId, userId, "studio.asset.approve", id);
    return approved;
  }

  @PostMapping("/assets/{id}/attach-campaign")
  public Asset attach(
      @PathVariable String orgId, @PathVariable String id, @RequestBody Map<String, Object> body) {
    String userId = authz.requirePermission(orgId, "ads.manage_creatives").userId();
    String campaignId = str(body, "campaignId", "");
    if (campaignId.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "campaignId required");
    }
    Asset attached = assets.attachCampaign(orgId, id, campaignId);
    users.audit(orgId, userId, "studio.asset.attach", id + "->" + campaignId);
    return attached;
  }

  /**
   * Imports an approved Studio asset into {@code lo_media_assets} so the existing Campaign Wizard /
   * MetaLaunchService path can publish it via {@code creativeMediaId} (no duplicate Meta publisher).
   */
  @PostMapping("/assets/{id}/export-wizard-media")
  public Map<String, Object> exportWizardMedia(
      @PathVariable String orgId, @PathVariable String id) throws Exception {
    String userId = authz.requirePermission(orgId, "ads.manage_creatives").userId();
    CreativeMediaService.MediaAsset media = wizardBridge.importApprovedAsset(orgId, userId, id);
    users.audit(orgId, userId, "studio.asset.export_wizard", id + "->" + media.id());
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("mediaId", media.id());
    out.put("mediaType", media.kind());
    out.put("mode", "upload");
    out.put(
        "note",
        "Use mediaId as creative.mediaId in the Campaign Wizard — Meta publish stays on MetaLaunchService");
    return out;
  }

  @PostMapping("/images/jobs")
  public Map<String, Object> enqueueImage(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) throws Exception {
    String userId = access.requireMembership(orgId);
    quotas.assertCanUseAi(orgId);
    usage.assertWithinLimits(orgId);
    if (!aiConfig.hasAnyConfiguration(orgId, userId)) {
      throw new ResponseStatusException(HttpStatus.FAILED_DEPENDENCY, "AI_CONFIGURATION_REQUIRED");
    }
    String prompt = str(body, "prompt", "");
    if (prompt.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "prompt is required");
    }
    String jobType = str(body, "jobType", "image_generate");
    String provider = str(body, "provider", "openai");
    String model = str(body, "model", "");
    String idempotency = str(body, "idempotencyKey", null);
    Map<String, Object> input = new LinkedHashMap<>();
    input.put("prompt", prompt);
    input.put("size", str(body, "size", "1024x1024"));
    input.put("editInstruction", str(body, "editInstruction", ""));
    input.put("referenceImageUrl", str(body, "referenceImageUrl", ""));
    input.put("propertyId", str(body, "propertyId", null));
    input.put("campaignId", str(body, "campaignId", null));
    input.put("placement", str(body, "placement", "facebook_feed"));
    input.put("headline", str(body, "headline", null));
    input.put("primaryText", str(body, "primaryText", null));
    input.put("name", str(body, "name", null));
    var job =
        jobs.enqueue(
            orgId,
            userId,
            jobType,
            provider,
            model.isBlank() ? null : model,
            idempotency,
            mapper.writeValueAsString(input),
            str(body, "assetId", null));
    return toJobMap(job);
  }

  @GetMapping("/images/jobs/{jobId}")
  public Map<String, Object> getJob(@PathVariable String orgId, @PathVariable String jobId) {
    access.requireMembership(orgId);
    return jobs.find(orgId, jobId)
        .map(this::toJobMap)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Job not found"));
  }

  @GetMapping("/images/jobs")
  public Map<String, Object> listJobs(@PathVariable String orgId) {
    access.requireMembership(orgId);
    return Map.of("items", jobs.listForOrg(orgId, 30).stream().map(this::toJobMap).toList());
  }

  @PostMapping("/videos/jobs")
  public Map<String, Object> enqueueVideo(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) throws Exception {
    String userId = access.requireMembership(orgId);
    quotas.assertCanUseAi(orgId);
    usage.assertWithinLimits(orgId);
    if (!geminiVideo.configured()) {
      throw new ResponseStatusException(
          HttpStatus.FAILED_DEPENDENCY,
          "GEMINI_API_KEY required for AI video generation — refusing to queue a fake job");
    }
    String script = str(body, "script", str(body, "prompt", ""));
    if (script.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "script or prompt is required");
    }
    int duration = GeminiVideoClient.clampDuration(intVal(body.get("durationSec"), 8));
    Map<String, Object> input = new LinkedHashMap<>();
    input.put("script", script);
    input.put("prompt", script);
    input.put("durationSec", duration);
    input.put("aspectRatio", str(body, "aspectRatio", "9:16"));
    input.put("propertyId", str(body, "propertyId", null));
    input.put("campaignId", str(body, "campaignId", null));
    input.put("headline", str(body, "headline", "Property short"));
    input.put("primaryText", str(body, "primaryText", ""));
    input.put("referenceImageUrl", str(body, "referenceImageUrl", str(body, "imageUrl", null)));
    input.put("videoType", str(body, "videoType", "short_ad"));
    input.put("ctaText", str(body, "ctaText", "Learn more"));
    input.put("logoUrl", str(body, "logoUrl", null));
    input.put("musicUrl", str(body, "musicUrl", null));
    input.put("avatarVideoUrl", str(body, "avatarVideoUrl", null));
    input.put("compose", body.get("compose"));
    var job =
        jobs.enqueue(
            orgId,
            userId,
            "video_generate",
            "gemini",
            geminiVideo.model(),
            str(body, "idempotencyKey", null),
            mapper.writeValueAsString(input),
            null);
    return toJobMap(job);
  }

  @GetMapping("/videos/jobs/{jobId}")
  public Map<String, Object> getVideoJob(@PathVariable String orgId, @PathVariable String jobId) {
    return getJob(orgId, jobId);
  }

  /**
   * FFmpeg final composition: property footage/base clip + optional avatar PiP, captions, logo,
   * music, CTA. Does not invent output when ffmpeg or storage is missing.
   */
  @PostMapping("/videos/compose/jobs")
  public Map<String, Object> enqueueCompose(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) throws Exception {
    String userId = access.requireMembership(orgId);
    quotas.assertCanUseAi(orgId);
    usage.assertWithinLimits(orgId);
    if (!ffmpeg.available()) {
      throw new ResponseStatusException(
          HttpStatus.FAILED_DEPENDENCY, "ffmpeg not available for video composition");
    }
    String baseVideoUrl = str(body, "baseVideoUrl", "");
    if (baseVideoUrl.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "baseVideoUrl is required");
    }
    Map<String, Object> input = new LinkedHashMap<>();
    input.put("baseVideoUrl", baseVideoUrl);
    input.put("avatarVideoUrl", str(body, "avatarVideoUrl", null));
    input.put("logoUrl", str(body, "logoUrl", null));
    input.put("musicUrl", str(body, "musicUrl", null));
    input.put("captionText", str(body, "captionText", str(body, "headline", "")));
    input.put("ctaText", str(body, "ctaText", "Learn more"));
    input.put("aspectRatio", str(body, "aspectRatio", "9:16"));
    input.put("propertyId", str(body, "propertyId", null));
    input.put("campaignId", str(body, "campaignId", null));
    input.put("headline", str(body, "headline", "Composed video"));
    var job =
        jobs.enqueue(
            orgId,
            userId,
            "video_compose",
            "ffmpeg",
            "compose",
            str(body, "idempotencyKey", null),
            mapper.writeValueAsString(input),
            null);
    return toJobMap(job);
  }

  @GetMapping("/creators")
  public Map<String, Object> listCreators(@PathVariable String orgId) {
    access.requireMembership(orgId);
    return Map.of("items", creators.list(orgId, 50), "heygenConfigured", heygen.configured());
  }

  /** Public/private HeyGen voices for the Voice ID picker (photo avatars need an explicit voice). */
  @GetMapping("/creators/voices")
  public Map<String, Object> listCreatorVoices(
      @PathVariable String orgId, @RequestParam(defaultValue = "public") String type)
      throws Exception {
    access.requireMembership(orgId);
    if (!heygen.configured()) {
      return Map.of("items", java.util.List.of(), "heygenConfigured", false);
    }
    return Map.of("items", heygen.listVoices(type), "heygenConfigured", true);
  }

  @PostMapping("/creators/{creatorId}/voice")
  public Map<String, Object> updateCreatorVoice(
      @PathVariable String orgId,
      @PathVariable String creatorId,
      @RequestBody Map<String, Object> body) {
    authz.requirePermission(orgId, "ads.manage_creatives").userId();
    String voiceId = str(body, "voiceId", "");
    if (voiceId.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "voiceId is required");
    }
    creators
        .find(orgId, creatorId)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Creator not found"));
    try {
      var updated = creators.updateVoiceId(orgId, creatorId, voiceId);
      return Map.of("creator", updated, "note", "Voice saved for presenter videos");
    } catch (IllegalArgumentException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
    }
  }

  @PostMapping("/creators")
  public Map<String, Object> createCreator(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) throws Exception {
    String userId = authz.requirePermission(orgId, "ads.manage_creatives").userId();
    boolean consent = Boolean.TRUE.equals(body.get("consentAccepted")) || isTruthy(body.get("consentAccepted"));
    if (!consent) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "Explicit likeness consent is required");
    }
    String name = str(body, "displayName", "");
    if (name.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "displayName is required");
    }
    String refPath = str(body, "referenceMediaPath", null);
    if (refPath != null && !refPath.isBlank() && !refPath.startsWith(orgId + "/")) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cross-tenant media path rejected");
    }
    var creator =
        creators.create(
            orgId,
            userId,
            name,
            str(body, "profilePhotoUrl", null),
            str(body, "referenceMediaUrl", null),
            refPath,
            str(body, "voiceId", null),
            str(body, "language", "en"),
            str(body, "description", null),
            true,
            str(
                body,
                "consentText",
                "I confirm I own or have permission to use this likeness for AI avatar generation."));
    users.audit(orgId, userId, "studio.creator.create", creator.id());
    if (heygen.configured()
        && (creator.referenceMediaUrl() != null || creator.profilePhotoUrl() != null)) {
      var job = enqueueAvatarCreateJob(orgId, userId, creator.id());
      return Map.of("creator", creator, "job", toJobMap(job));
    }
    return Map.of(
        "creator",
        creator,
        "note",
        heygen.configured()
            ? "Creator saved — upload a reference photo, select this creator, then Provision avatar"
            : "Creator saved locally — set HEYGEN_API_KEY to provision avatars");
  }

  /**
   * Attach a reference photo to an existing creator and enqueue HeyGen avatar provisioning. Fixes
   * creators stuck at {@code pending_provider} after create-without-photo.
   */
  @PostMapping("/creators/{creatorId}/provision")
  public Map<String, Object> provisionCreator(
      @PathVariable String orgId,
      @PathVariable String creatorId,
      @RequestBody(required = false) Map<String, Object> body)
      throws Exception {
    String userId = authz.requirePermission(orgId, "ads.manage_creatives").userId();
    if (!heygen.configured()) {
      throw new ResponseStatusException(HttpStatus.FAILED_DEPENDENCY, "HEYGEN_API_KEY required");
    }
    var creator =
        creators
            .find(orgId, creatorId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Creator not found"));
    if ("revoked".equals(creator.status())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "Creator consent was revoked");
    }
    if ("ready".equals(creator.status())
        && creator.providerAvatarId() != null
        && !creator.providerAvatarId().isBlank()) {
      return Map.of("creator", creator, "note", "Avatar already ready");
    }

    Map<String, Object> req = body == null ? Map.of() : body;
    String photoUrl = str(req, "referenceMediaUrl", null);
    if (photoUrl == null || photoUrl.isBlank()) {
      photoUrl = str(req, "profilePhotoUrl", null);
    }
    String refPath = str(req, "referenceMediaPath", null);
    if (refPath != null && !refPath.isBlank() && !refPath.startsWith(orgId + "/")) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cross-tenant media path rejected");
    }

    boolean hasMedia =
        (creator.referenceMediaUrl() != null && !creator.referenceMediaUrl().isBlank())
            || (creator.profilePhotoUrl() != null && !creator.profilePhotoUrl().isBlank());
    if (photoUrl != null && !photoUrl.isBlank()) {
      creator =
          creators.attachReferenceMedia(orgId, creatorId, photoUrl, photoUrl, refPath);
      hasMedia = true;
    }
    if (!hasMedia) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST,
          "Upload a reference photo first, then provision this creator");
    }

    var job = enqueueAvatarCreateJob(orgId, userId, creatorId);
    users.audit(orgId, userId, "studio.creator.provision", creatorId);
    creator = creators.find(orgId, creatorId).orElse(creator);
    return Map.of(
        "creator",
        creator,
        "job",
        toJobMap(job),
        "note",
        "Avatar provisioning queued with HeyGen");
  }

  private AiJobStore.AiJob enqueueAvatarCreateJob(String orgId, String userId, String creatorId)
      throws Exception {
    String baseKey = "avatar-create-" + creatorId;
    var existing = jobs.findByIdempotency(orgId, baseKey);
    if (existing.isPresent()) {
      String status = existing.get().status();
      if ("queued".equals(status) || "processing".equals(status)) {
        return existing.get();
      }
      // Prior attempt finished (completed/failed) — allow a new paid attempt only via explicit
      // provision with a distinct idempotency key (never silently duplicate an in-flight job).
      if ("completed".equals(status)) {
        var creator = creators.find(orgId, creatorId).orElse(null);
        if (creator != null
            && "ready".equals(creator.status())
            && creator.providerAvatarId() != null
            && !creator.providerAvatarId().isBlank()) {
          return existing.get();
        }
      }
      baseKey = "avatar-create-" + creatorId + "-r" + System.currentTimeMillis();
    }
    Map<String, Object> input = Map.of("creatorId", creatorId);
    return jobs.enqueue(
        orgId,
        userId,
        "avatar_create",
        "heygen",
        "photo_avatar",
        baseKey,
        mapper.writeValueAsString(input),
        null);
  }

  @PostMapping("/creators/{creatorId}/revoke")
  public Map<String, Object> revokeCreator(
      @PathVariable String orgId, @PathVariable String creatorId) {
    String userId = authz.requirePermission(orgId, "ads.manage_creatives").userId();
    var existing =
        creators
            .find(orgId, creatorId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Creator not found"));
    String providerAvatarId = existing.providerAvatarId();
    boolean remoteDeleted = false;
    String remoteError = null;
    if (heygen.configured() && providerAvatarId != null && !providerAvatarId.isBlank()) {
      try {
        remoteDeleted = heygen.deleteAvatar(providerAvatarId);
      } catch (Exception e) {
        remoteError = e.getMessage() == null ? "HeyGen delete failed" : e.getMessage();
        log.warn(
            "HeyGen remote avatar delete failed creatorId={} (details redacted)",
            creatorId);
      }
    }
    var revoked = creators.revoke(orgId, creatorId, userId);
    creators.clearReferenceMedia(orgId, creatorId);
    users.audit(
        orgId,
        userId,
        "studio.creator.revoke",
        creatorId
            + " remoteDeleted="
            + remoteDeleted
            + (remoteError == null ? "" : " remoteError=yes"));
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("status", "revoked");
    out.put("id", creatorId);
    out.put("remoteDeleted", remoteDeleted);
    out.put("consentPreserved", revoked.consentText() != null);
    out.put("revokedAt", revoked.revokedAt() == null ? null : revoked.revokedAt().toString());
    out.put("revokedBy", revoked.revokedBy());
    if (remoteError != null) {
      out.put("remoteDeleteWarning", "HeyGen remote delete failed — local revoke still applied");
    }
    return out;
  }

  @PostMapping("/creators/{creatorId}/videos/jobs")
  public Map<String, Object> enqueueAvatarVideo(
      @PathVariable String orgId,
      @PathVariable String creatorId,
      @RequestBody Map<String, Object> body)
      throws Exception {
    String userId = authz.requirePermission(orgId, "ads.manage_creatives").userId();
    quotas.assertCanUseAi(orgId);
    usage.assertWithinLimits(orgId);
    if (!heygen.configured()) {
      throw new ResponseStatusException(HttpStatus.FAILED_DEPENDENCY, "HEYGEN_API_KEY required");
    }
    var creator =
        creators
            .find(orgId, creatorId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Creator not found"));
    if (!"ready".equals(creator.status())
        && (creator.providerAvatarId() == null || creator.providerAvatarId().isBlank())) {
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "Creator avatar is not ready (status=" + creator.status() + ")");
    }
    String script = str(body, "script", "");
    if (script.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "script is required");
    }
    String voiceId = str(body, "voiceId", null);
    if (voiceId == null || voiceId.isBlank()) {
      voiceId = creator.voiceId();
    }
    if (voiceId == null || voiceId.isBlank()) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST,
          "voiceId is required — photo avatars have no default HeyGen voice. "
              + "Pick a voice and save it on the creator, then generate again.");
    }
    if (creator.voiceId() == null
        || creator.voiceId().isBlank()
        || !voiceId.equals(creator.voiceId())) {
      try {
        creators.updateVoiceId(orgId, creatorId, voiceId);
      } catch (IllegalArgumentException ignored) {
        // Non-fatal: job input still carries voiceId.
      }
    }
    Map<String, Object> input = new LinkedHashMap<>();
    input.put("creatorId", creatorId);
    input.put("script", script);
    input.put("voiceId", voiceId);
    input.put("aspectRatio", str(body, "aspectRatio", "9:16"));
    input.put("propertyId", str(body, "propertyId", null));
    input.put("campaignId", str(body, "campaignId", null));
    var job =
        jobs.enqueue(
            orgId,
            userId,
            "avatar_video",
            "heygen",
            "avatar_video",
            str(body, "idempotencyKey", null),
            mapper.writeValueAsString(input),
            null);
    return toJobMap(job);
  }

  private static boolean isTruthy(Object v) {
    if (v instanceof Boolean b) return b;
    if (v == null) return false;
    String s = String.valueOf(v).trim().toLowerCase();
    return s.equals("true") || s.equals("1") || s.equals("yes");
  }

  private Map<String, Object> toJobMap(AiJobStore.AiJob job) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", job.id());
    m.put("status", job.status());
    m.put("jobType", job.jobType());
    m.put("progress", job.progress());
    m.put("provider", job.provider());
    m.put("model", job.model());
    m.put("errorMessage", job.errorMessage());
    m.put("resultJson", job.resultJson());
    m.put("attempts", job.attempts());
    m.put("assetId", job.assetId());
    m.put("createdAt", job.createdAt() == null ? null : job.createdAt().toString());
    m.put("completedAt", job.completedAt() == null ? null : job.completedAt().toString());
    String phase = VideoPipelinePhase.QUEUED.wire();
    String errorKind = null;
    try {
      JsonNode rj =
          mapper.readTree(
              job.resultJson() == null || job.resultJson().isBlank() ? "{}" : job.resultJson());
      phase = VideoJobCheckpoint.phaseOf(rj);
      if ("completed".equals(job.status())) {
        phase = VideoPipelinePhase.COMPLETED.wire();
      } else if ("failed".equals(job.status())) {
        phase = VideoPipelinePhase.FAILED.wire();
      } else if ("queued".equals(job.status()) && VideoPipelinePhase.QUEUED.wire().equals(phase)) {
        phase = VideoPipelinePhase.QUEUED.wire();
      } else if ("processing".equals(job.status())
          && VideoPipelinePhase.QUEUED.wire().equals(phase)
          && "video_generate".equals(job.jobType())) {
        phase = VideoPipelinePhase.GENERATING.wire();
      }
      String ek = rj.path("errorKind").asText("");
      if (!ek.isBlank()) {
        errorKind = StudioJobErrorKind.fromWire(ek).wire();
      }
    } catch (Exception ignored) {
    }
    if (errorKind == null && job.errorMessage() != null && job.errorMessage().startsWith("[")) {
      int close = job.errorMessage().indexOf(']');
      if (close > 1) {
        errorKind =
            StudioJobErrorKind.fromWire(job.errorMessage().substring(1, close)).wire();
      }
    }
    m.put("phase", phase);
    if (errorKind != null) {
      m.put("errorKind", errorKind);
    }
    return m;
  }

  /**
   * Private bucket URLs in {@code image_url}/{@code video_url} expire; refresh from storage path for
   * Studio preview/library rendering.
   */
  private Asset withFreshDisplayUrls(Asset a) {
    if (a == null || !storage.configured()) {
      return a;
    }
    String path = a.imageStoragePath();
    if (path == null || path.isBlank()) {
      return a;
    }
    try {
      String signed =
          storage
              .createSignedUrlForOrg(a.orgId(), path, ASSET_PREVIEW_TTL_SECONDS)
              .orElse(null);
      if (signed == null || signed.isBlank()) {
        return a;
      }
      boolean videoLike =
          a.mediaKind() != null
              && !"image".equalsIgnoreCase(a.mediaKind())
              && (a.videoUrl() != null && !a.videoUrl().isBlank());
      return new Asset(
          a.id(),
          a.orgId(),
          a.campaignId(),
          a.propertyId(),
          a.name(),
          a.placement(),
          a.primaryText(),
          a.headline(),
          a.description(),
          a.callToAction(),
          videoLike ? a.imageUrl() : signed,
          a.imageStoragePath(),
          a.mediaKind(),
          videoLike ? signed : a.videoUrl(),
          a.durationSec(),
          a.source(),
          a.status(),
          a.approvedAt(),
          a.createdBy(),
          a.updatedAt());
    } catch (Exception e) {
      log.debug("Studio asset signed URL refresh skipped for {}: {}", a.id(), e.getMessage());
      return a;
    }
  }

  private static double estimateTextCost(int prompt, int completion) {
    // Rough OpenAI-class estimate only — labeled estimated in UI
    return (prompt * 0.00000015) + (completion * 0.0000006);
  }

  private static String str(Map<String, Object> body, String key, String fallback) {
    Object v = body.get(key);
    if (v == null) return fallback;
    String s = String.valueOf(v).trim();
    return s.isEmpty() ? fallback : s;
  }

  private static int intVal(Object v, int fallback) {
    if (v instanceof Number n) return n.intValue();
    try {
      return Integer.parseInt(String.valueOf(v));
    } catch (Exception e) {
      return fallback;
    }
  }
}
