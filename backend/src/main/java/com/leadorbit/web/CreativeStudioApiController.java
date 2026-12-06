package com.leadorbit.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.ai.AiConfigResolver;
import com.leadorbit.ai.ProviderAiGateway;
import com.leadorbit.billing.QuotaService;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.AiJobStore;
import com.leadorbit.store.AiUsageStore;
import com.leadorbit.store.CreativeAssetStore;
import com.leadorbit.store.CreativeAssetStore.Asset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/orgs/{orgId}/creative-studio")
public class CreativeStudioApiController {

  private final OrgAccessService access;
  private final AiConfigResolver aiConfig;
  private final ProviderAiGateway gateway;
  private final CreativeAssetStore assets;
  private final AiJobStore jobs;
  private final AiUsageStore usage;
  private final QuotaService quotas;
  private final ObjectMapper mapper;

  public CreativeStudioApiController(
      OrgAccessService access,
      AiConfigResolver aiConfig,
      ProviderAiGateway gateway,
      CreativeAssetStore assets,
      AiJobStore jobs,
      AiUsageStore usage,
      QuotaService quotas,
      ObjectMapper mapper) {
    this.access = access;
    this.aiConfig = aiConfig;
    this.gateway = gateway;
    this.assets = assets;
    this.jobs = jobs;
    this.usage = usage;
    this.quotas = quotas;
    this.mapper = mapper;
  }

  @GetMapping("/assets")
  public Map<String, Object> listAssets(@PathVariable String orgId) {
    access.requireMembership(orgId);
    return Map.of("items", assets.list(orgId, 50));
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
    String userId = access.requireMembership(orgId);
    return assets.restoreVersion(orgId, id, versionId, userId);
  }

  @PostMapping("/assets/{id}/approve")
  public Asset approve(@PathVariable String orgId, @PathVariable String id) {
    access.requireMembership(orgId);
    return assets.approve(orgId, id);
  }

  @PostMapping("/assets/{id}/attach-campaign")
  public Asset attach(
      @PathVariable String orgId, @PathVariable String id, @RequestBody Map<String, Object> body) {
    access.requireMembership(orgId);
    String campaignId = str(body, "campaignId", "");
    if (campaignId.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "campaignId required");
    }
    return assets.attachCampaign(orgId, id, campaignId);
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
    return m;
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
