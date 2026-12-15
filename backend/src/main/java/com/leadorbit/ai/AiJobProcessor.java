package com.leadorbit.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.media.SupabaseStorageService;
import com.leadorbit.store.AiCreatorStore;
import com.leadorbit.store.AiJobStore;
import com.leadorbit.store.AiJobStore.AiJob;
import com.leadorbit.store.AiUsageStore;
import com.leadorbit.store.CreativeAssetStore;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class AiJobProcessor {

  private static final Logger log = LoggerFactory.getLogger(AiJobProcessor.class);

  private final AiJobStore jobs;
  private final ProviderAiGateway gateway;
  private final GeminiVideoClient geminiVideo;
  private final HeyGenClient heygen;
  private final SupabaseStorageService storage;
  private final CreativeAssetStore creatives;
  private final AiCreatorStore creators;
  private final AiUsageStore usage;
  private final ObjectMapper mapper;

  public AiJobProcessor(
      AiJobStore jobs,
      ProviderAiGateway gateway,
      GeminiVideoClient geminiVideo,
      HeyGenClient heygen,
      SupabaseStorageService storage,
      CreativeAssetStore creatives,
      AiCreatorStore creators,
      AiUsageStore usage,
      ObjectMapper mapper) {
    this.jobs = jobs;
    this.gateway = gateway;
    this.geminiVideo = geminiVideo;
    this.heygen = heygen;
    this.storage = storage;
    this.creatives = creatives;
    this.creators = creators;
    this.usage = usage;
    this.mapper = mapper;
  }

  @Scheduled(fixedDelayString = "${leadorbit.ai.jobs.poll-ms:3000}")
  public void poll() {
    List<AiJob> batch;
    try {
      batch = jobs.claimQueued(3);
    } catch (Exception e) {
      log.debug("AI job poll skipped: {}", e.getMessage());
      return;
    }
    for (AiJob job : batch) {
      try {
        process(job);
      } catch (Exception e) {
        String safe =
            com.leadorbit.web.ErrorSanitizer.sanitize(
                e.getMessage() == null ? "Job failed" : e.getMessage());
        log.warn("AI job {} failed: {}", job.id(), safe);
        jobs.markFailed(job.id(), safe);
        usage.recordExtended(
            job.orgId(),
            job.userId(),
            job.jobType(),
            job.provider(),
            job.model(),
            0,
            0,
            0,
            null,
            false,
            safe,
            null);
      }
    }
  }

  private void process(AiJob job) throws Exception {
    String type = job.jobType() == null ? "" : job.jobType();
    switch (type) {
      case "video_generate" -> processVideo(job);
      case "avatar_create" -> processAvatarCreate(job);
      case "avatar_video" -> processAvatarVideo(job);
      default -> processImage(job);
    }
  }

  private void processImage(AiJob job) throws Exception {
    jobs.markProgress(job.id(), 25);
    JsonNode input = mapper.readTree(job.inputJson() == null ? "{}" : job.inputJson());
    String prompt = input.path("prompt").asText("");
    String size = input.path("size").asText("1024x1024");
    String editInstruction = input.path("editInstruction").asText("");
    String provider = job.provider() == null ? "openai" : job.provider();

    if ("image_edit".equals(job.jobType()) && !editInstruction.isBlank()) {
      prompt =
          "Edit this real-estate advertising visual. Instruction: "
              + editInstruction
              + ". Do not invent amenities. Preserve property identity. Base context: "
              + prompt;
    }

    jobs.markProgress(job.id(), 45);
    // Images stay on OpenAI (or other BYOK providers via ProviderAiGateway) — not Gemini video.
    ProviderAiGateway.ImageOutcome image =
        gateway.generateImage(job.orgId(), job.userId(), provider, job.model(), prompt, size);
    String usedProvider = image.provider();
    String model = image.model();
    double cost = 0.04;
    String publicUrl = image.url();
    String storagePath = null;
    if (image.bytes() != null && image.bytes().length > 0) {
      if (storage.configured()) {
        var uploaded =
            storage.upload(
                job.orgId(),
                "ai-images",
                "gen-" + job.id() + ".png",
                image.contentType() == null ? "image/png" : image.contentType(),
                image.bytes());
        if (uploaded.ok()) {
          publicUrl = uploaded.publicUrl();
          storagePath = uploaded.path();
        } else if (publicUrl == null || publicUrl.isBlank()) {
          throw new IllegalStateException("Storage upload failed: " + uploaded.error());
        }
      } else if (publicUrl == null || publicUrl.isBlank()) {
        throw new IllegalStateException(
            "Generated image bytes available but Supabase Storage is not configured");
      }
    }

    jobs.markProgress(job.id(), 70);
    if (publicUrl == null || publicUrl.isBlank()) {
      throw new IllegalStateException("No image URL after generation");
    }

    String assetId = job.assetId();
    if (assetId != null && !assetId.isBlank()) {
      var existing = creatives.find(job.orgId(), assetId);
      if (existing.isEmpty()) {
        throw new IllegalStateException("Asset not found for job organization");
      }
      var a = existing.get();
      creatives.updateFields(
          job.orgId(),
          assetId,
          job.userId(),
          a.primaryText(),
          a.headline(),
          a.description(),
          a.callToAction(),
          publicUrl,
          storagePath,
          a.placement());
    }

    Map<String, Object> result = new LinkedHashMap<>();
    result.put("url", publicUrl);
    result.put("storagePath", storagePath);
    result.put("provider", usedProvider);
    result.put("model", model);
    result.put("assetId", assetId);
    jobs.markCompleted(job.id(), mapper.writeValueAsString(result));
    usage.recordExtended(
        job.orgId(),
        job.userId(),
        job.jobType(),
        usedProvider,
        model,
        0,
        0,
        1,
        null,
        true,
        prompt,
        cost);
  }

  private void processVideo(AiJob job) throws Exception {
    jobs.markProgress(job.id(), 10);
    JsonNode input = mapper.readTree(job.inputJson() == null ? "{}" : job.inputJson());
    String prompt = input.path("prompt").asText("");
    if (prompt.isBlank()) {
      prompt = input.path("script").asText("");
    }
    int duration = input.path("durationSec").asInt(8);
    String aspect = input.path("aspectRatio").asText("9:16");
    String propertyId = input.path("propertyId").asText(null);
    String campaignId = input.path("campaignId").asText(null);
    String headline = input.path("headline").asText("Property video");
    String primary = input.path("primaryText").asText("");
    String referenceImageUrl = input.path("referenceImageUrl").asText("");
    if (referenceImageUrl.isBlank()) {
      referenceImageUrl = input.path("imageUrl").asText("");
    }

    if (!geminiVideo.configured()) {
      throw new IllegalStateException(
          "GEMINI_API_KEY not configured — refusing to invent a completed video");
    }
    if (!storage.configured()) {
      throw new IllegalStateException(
          "Supabase Storage is required to persist Gemini videos — configure SUPABASE_SERVICE_ROLE_KEY");
    }

    jobs.markProgress(job.id(), 20);
    var video =
        geminiVideo.generateVideo(
            prompt,
            duration,
            aspect,
            referenceImageUrl.isBlank() ? null : referenceImageUrl,
            pct -> jobs.markProgress(job.id(), pct));

    jobs.markProgress(job.id(), 92);
    var uploaded =
        storage.upload(
            job.orgId(),
            "ai-videos",
            "veo-" + job.id() + ".mp4",
            video.contentType(),
            video.bytes());
    if (!uploaded.ok() || uploaded.publicUrl() == null || uploaded.publicUrl().isBlank()) {
      throw new IllegalStateException(
          "Supabase upload failed for Gemini video: " + uploaded.error());
    }
    String publicUrl =
        uploaded.signedUrl() != null && !uploaded.signedUrl().isBlank()
            ? uploaded.signedUrl()
            : uploaded.publicUrl();

    var asset =
        creatives.createVideo(
            job.orgId(),
            job.userId(),
            campaignId,
            propertyId,
            headline,
            "instagram_reels",
            primary,
            headline,
            "",
            "LEARN_MORE",
            publicUrl,
            video.durationSec(),
            "gemini-omni");

    double estimatedCost = video.durationSec() * 0.07; // ~720p Omni Flash estimate
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("url", publicUrl);
    result.put("storagePath", uploaded.path());
    result.put("durationSec", video.durationSec());
    result.put("provider", "gemini");
    result.put("model", video.model());
    result.put("interactionId", video.interactionId());
    result.put("assetId", asset.id());
    result.put("estimatedCostUsd", estimatedCost);
    jobs.markCompleted(job.id(), mapper.writeValueAsString(result));
    usage.recordExtended(
        job.orgId(),
        job.userId(),
        job.jobType(),
        "gemini",
        video.model(),
        0,
        0,
        0,
        campaignId,
        true,
        prompt,
        estimatedCost);
  }

  private void processAvatarCreate(AiJob job) throws Exception {
    jobs.markProgress(job.id(), 20);
    JsonNode input = mapper.readTree(job.inputJson() == null ? "{}" : job.inputJson());
    String creatorId = input.path("creatorId").asText("");
    var creator =
        creators
            .find(job.orgId(), creatorId)
            .orElseThrow(() -> new IllegalStateException("Creator not found"));
    if (!creator.consentAccepted()) {
      throw new IllegalStateException("Creator consent missing");
    }
    String imageUrl = creator.referenceMediaUrl();
    if (imageUrl == null || imageUrl.isBlank()) {
      imageUrl = creator.profilePhotoUrl();
    }
    if (imageUrl == null || imageUrl.isBlank()) {
      throw new IllegalStateException("Creator reference photo/video URL required for HeyGen");
    }
    jobs.markProgress(job.id(), 50);
    var created = heygen.createPhotoAvatar(creator.displayName(), imageUrl);
    creators.markProvider(
        job.orgId(), creatorId, created.avatarId(), mapAvatarStatus(created.status()), null);
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("creatorId", creatorId);
    result.put("providerAvatarId", created.avatarId());
    result.put("status", created.status());
    jobs.markCompleted(job.id(), mapper.writeValueAsString(result));
  }

  private void processAvatarVideo(AiJob job) throws Exception {
    jobs.markProgress(job.id(), 15);
    JsonNode input = mapper.readTree(job.inputJson() == null ? "{}" : job.inputJson());
    String creatorId = input.path("creatorId").asText("");
    String script = input.path("script").asText("");
    String aspect = input.path("aspectRatio").asText("9:16");
    String propertyId = input.path("propertyId").asText(null);
    String campaignId = input.path("campaignId").asText(null);
    var creator =
        creators
            .find(job.orgId(), creatorId)
            .orElseThrow(() -> new IllegalStateException("Creator not found"));
    if (creator.providerAvatarId() == null || creator.providerAvatarId().isBlank()) {
      throw new IllegalStateException("Creator avatar is not ready yet");
    }
    if (script.isBlank()) {
      throw new IllegalStateException("Script is required for avatar video");
    }
    jobs.markProgress(job.id(), 35);
    var started =
        heygen.generateAvatarVideo(
            creator.providerAvatarId(), script, creator.voiceId(), aspect);
    // Poll briefly for completion (HeyGen is async).
    HeyGenClient.VideoResult latest = started;
    for (int i = 0; i < 40; i++) {
      jobs.markProgress(job.id(), Math.min(90, 40 + i));
      Thread.sleep(3000);
      latest = heygen.getVideoStatus(started.videoId());
      String st = latest.status() == null ? "" : latest.status().toLowerCase();
      if ("completed".equals(st) || "success".equals(st)) {
        break;
      }
      if ("failed".equals(st) || "error".equals(st)) {
        throw new IllegalStateException("HeyGen video failed: " + latest.status());
      }
    }
    if (latest.videoUrl() == null || latest.videoUrl().isBlank()) {
      throw new IllegalStateException(
          "HeyGen video still processing — retry later with videoId " + started.videoId());
    }
    var asset =
        creatives.createVideo(
            job.orgId(),
            job.userId(),
            campaignId,
            propertyId,
            creator.displayName() + " presenter",
            "instagram_reels",
            script,
            creator.displayName(),
            "",
            "LEARN_MORE",
            latest.videoUrl(),
            null,
            "heygen-avatar",
            "presenter_video");
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("url", latest.videoUrl());
    result.put("videoId", started.videoId());
    result.put("assetId", asset.id());
    result.put("provider", "heygen");
    jobs.markCompleted(job.id(), mapper.writeValueAsString(result));
    usage.recordExtended(
        job.orgId(),
        job.userId(),
        job.jobType(),
        "heygen",
        "avatar_video",
        0,
        0,
        0,
        campaignId,
        true,
        script,
        0.5);
  }

  private static String mapAvatarStatus(String status) {
    if (status == null) return "processing";
    String s = status.toLowerCase();
    if (s.contains("complete") || s.contains("ready") || s.equals("active")) return "ready";
    if (s.contains("fail") || s.contains("error")) return "failed";
    return "processing";
  }
}
