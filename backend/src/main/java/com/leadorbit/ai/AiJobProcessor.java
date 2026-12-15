package com.leadorbit.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.media.FfmpegVideoComposer;
import com.leadorbit.media.SupabaseStorageService;
import com.leadorbit.store.AiCreatorStore;
import com.leadorbit.store.AiJobStore;
import com.leadorbit.store.AiJobStore.AiJob;
import com.leadorbit.store.AiUsageStore;
import com.leadorbit.store.CreativeAssetStore;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class AiJobProcessor {

  private static final Logger log = LoggerFactory.getLogger(AiJobProcessor.class);
  private static final Set<String> COMPOSE_VIDEO_TYPES =
      Set.of("promo", "short_ad", "reels", "walkthrough", "cinematic", "voiceover");

  private final AiJobStore jobs;
  private final ProviderAiGateway gateway;
  private final GeminiVideoClient geminiVideo;
  private final HeyGenClient heygen;
  private final FfmpegVideoComposer composer;
  private final SupabaseStorageService storage;
  private final CreativeAssetStore creatives;
  private final AiCreatorStore creators;
  private final AiUsageStore usage;
  private final ObjectMapper mapper;
  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();

  public AiJobProcessor(
      AiJobStore jobs,
      ProviderAiGateway gateway,
      GeminiVideoClient geminiVideo,
      HeyGenClient heygen,
      FfmpegVideoComposer composer,
      SupabaseStorageService storage,
      CreativeAssetStore creatives,
      AiCreatorStore creators,
      AiUsageStore usage,
      ObjectMapper mapper) {
    this.jobs = jobs;
    this.gateway = gateway;
    this.geminiVideo = geminiVideo;
    this.heygen = heygen;
    this.composer = composer;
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
      case "video_compose" -> processCompose(job);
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
    String referenceImageUrl = input.path("referenceImageUrl").asText("");
    String provider = job.provider() == null ? "openai" : job.provider();
    boolean isEdit = "image_edit".equals(job.jobType());

    ProviderAiGateway.ImageOutcome image;
    jobs.markProgress(job.id(), 45);
    if (isEdit) {
      if (referenceImageUrl.isBlank()) {
        throw new IllegalStateException(
            "image_edit requires referenceImageUrl — refusing prompt-only fake edit");
      }
      String editPrompt =
          editInstruction.isBlank()
              ? prompt
              : ("Edit this real-estate advertising visual. Instruction: "
                  + editInstruction
                  + ". Do not invent amenities. Preserve property identity. Base context: "
                  + prompt);
      image =
          gateway.editImage(
              job.orgId(), job.userId(), provider, job.model(), editPrompt, referenceImageUrl, size);
    } else {
      image =
          gateway.generateImage(job.orgId(), job.userId(), provider, job.model(), prompt, size);
    }

    String usedProvider = image.provider();
    String model = image.model();
    double cost = isEdit ? 0.05 : 0.04;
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
    result.put("mode", isEdit ? "edit" : "generate");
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
    String videoType = input.path("videoType").asText("short_ad");
    String ctaText = input.path("ctaText").asText("Learn more");
    String logoUrl = input.path("logoUrl").asText("");
    String musicUrl = input.path("musicUrl").asText("");
    String avatarVideoUrl = input.path("avatarVideoUrl").asText("");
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

    byte[] finalBytes = video.bytes();
    String composeSummary = null;
    boolean shouldCompose =
        COMPOSE_VIDEO_TYPES.contains(videoType)
            || input.path("compose").asBoolean(false)
            || !logoUrl.isBlank()
            || !musicUrl.isBlank()
            || !avatarVideoUrl.isBlank();
    if (shouldCompose && composer.available()) {
      jobs.markProgress(job.id(), 88);
      var composed =
          composer.compose(
              new FfmpegVideoComposer.ComposeRequest(
                  finalBytes,
                  null,
                  avatarVideoUrl.isBlank() ? null : avatarVideoUrl,
                  logoUrl.isBlank() ? null : logoUrl,
                  musicUrl.isBlank() ? null : musicUrl,
                  headline,
                  ctaText,
                  aspect,
                  0,
                  0));
      finalBytes = composed.bytes();
      composeSummary = composed.filterSummary();
    }

    jobs.markProgress(job.id(), 92);
    var uploaded =
        storage.upload(
            job.orgId(),
            "ai-videos",
            "gemini-" + job.id() + ".mp4",
            "video/mp4",
            finalBytes);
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
            composeSummary != null ? "gemini-omni+ffmpeg" : "gemini-omni");

    double estimatedCost = video.durationSec() * 0.07;
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("url", publicUrl);
    result.put("storagePath", uploaded.path());
    result.put("durationSec", video.durationSec());
    result.put("provider", "gemini");
    result.put("model", video.model());
    result.put("interactionId", video.interactionId());
    result.put("assetId", asset.id());
    result.put("estimatedCostUsd", estimatedCost);
    if (composeSummary != null) {
      result.put("compose", composeSummary);
    }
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

  private void processCompose(AiJob job) throws Exception {
    jobs.markProgress(job.id(), 15);
    if (!composer.available()) {
      throw new IllegalStateException("ffmpeg not available for video composition");
    }
    if (!storage.configured()) {
      throw new IllegalStateException("Supabase Storage required to persist composed videos");
    }
    JsonNode input = mapper.readTree(job.inputJson() == null ? "{}" : job.inputJson());
    String baseUrl = input.path("baseVideoUrl").asText("");
    if (baseUrl.isBlank()) {
      throw new IllegalStateException("baseVideoUrl is required for video_compose");
    }
    String aspect = input.path("aspectRatio").asText("9:16");
    String propertyId = input.path("propertyId").asText(null);
    String campaignId = input.path("campaignId").asText(null);
    String headline = input.path("headline").asText("Composed video");
    String caption = input.path("captionText").asText(headline);
    String cta = input.path("ctaText").asText("Learn more");
    jobs.markProgress(job.id(), 40);
    var composed =
        composer.compose(
            new FfmpegVideoComposer.ComposeRequest(
                null,
                baseUrl,
                blankToNull(input.path("avatarVideoUrl").asText("")),
                blankToNull(input.path("logoUrl").asText("")),
                blankToNull(input.path("musicUrl").asText("")),
                caption,
                cta,
                aspect,
                0,
                0));
    jobs.markProgress(job.id(), 85);
    var uploaded =
        storage.upload(
            job.orgId(),
            "ai-videos",
            "compose-" + job.id() + ".mp4",
            composed.contentType(),
            composed.bytes());
    if (!uploaded.ok() || uploaded.publicUrl() == null || uploaded.publicUrl().isBlank()) {
      throw new IllegalStateException("Supabase upload failed: " + uploaded.error());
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
            caption,
            headline,
            "",
            "LEARN_MORE",
            publicUrl,
            null,
            "ffmpeg-compose");
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("url", publicUrl);
    result.put("storagePath", uploaded.path());
    result.put("assetId", asset.id());
    result.put("compose", composed.filterSummary());
    result.put("provider", "ffmpeg");
    jobs.markCompleted(job.id(), mapper.writeValueAsString(result));
    usage.recordExtended(
        job.orgId(),
        job.userId(),
        job.jobType(),
        "ffmpeg",
        "compose",
        0,
        0,
        0,
        campaignId,
        true,
        composed.filterSummary(),
        0.01);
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
    jobs.markProgress(job.id(), 40);
    var created = heygen.createPhotoAvatar(creator.displayName(), imageUrl);
    String status = created.status();
    String avatarId = created.avatarId();
    // Photo avatar create returns an id usable for video; poll when status is not terminal.
    String mapped = mapAvatarStatus(status);
    if (!"ready".equals(mapped) && !"failed".equals(mapped) && avatarId != null && !avatarId.isBlank()) {
      for (int i = 0; i < 20; i++) {
        jobs.markProgress(job.id(), Math.min(90, 45 + i * 2));
        Thread.sleep(2000);
        var latest = heygen.getPhotoAvatar(avatarId);
        status = latest.status();
        mapped = mapAvatarStatus(status);
        if (latest.avatarId() != null && !latest.avatarId().isBlank()) {
          avatarId = latest.avatarId();
        }
        creators.markProvider(job.orgId(), creatorId, avatarId, mapped, null);
        if ("ready".equals(mapped) || "failed".equals(mapped)) {
          break;
        }
      }
    }
    // If create returned an id but status stayed ambiguous, mark ready so video jobs can proceed.
    String finalStatus =
        "failed".equals(mapped)
            ? "failed"
            : (avatarId != null && !avatarId.isBlank() ? "ready" : mapped);
    creators.markProvider(
        job.orgId(),
        creatorId,
        avatarId,
        finalStatus,
        "failed".equals(finalStatus) ? "HeyGen avatar status=" + status : null);
    if ("failed".equals(finalStatus) || avatarId == null || avatarId.isBlank()) {
      throw new IllegalStateException("HeyGen avatar provisioning failed: " + status);
    }
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("creatorId", creatorId);
    result.put("providerAvatarId", avatarId);
    result.put("status", finalStatus);
    jobs.markCompleted(job.id(), mapper.writeValueAsString(result));
    usage.recordExtended(
        job.orgId(),
        job.userId(),
        job.jobType(),
        "heygen",
        "photo_avatar",
        0,
        0,
        0,
        null,
        true,
        creator.displayName(),
        0.1);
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
    HeyGenClient.VideoResult latest = started;
    for (int i = 0; i < 60; i++) {
      jobs.markProgress(job.id(), Math.min(85, 40 + i));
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

    String publicUrl = latest.videoUrl();
    String storagePath = null;
    if (storage.configured()) {
      jobs.markProgress(job.id(), 90);
      byte[] bytes = downloadBytes(latest.videoUrl());
      var uploaded =
          storage.upload(
              job.orgId(), "ai-videos", "heygen-" + job.id() + ".mp4", "video/mp4", bytes);
      if (uploaded.ok() && uploaded.publicUrl() != null && !uploaded.publicUrl().isBlank()) {
        publicUrl =
            uploaded.signedUrl() != null && !uploaded.signedUrl().isBlank()
                ? uploaded.signedUrl()
                : uploaded.publicUrl();
        storagePath = uploaded.path();
      }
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
            publicUrl,
            null,
            "heygen-avatar",
            "presenter_video");
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("url", publicUrl);
    result.put("storagePath", storagePath);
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

  private byte[] downloadBytes(String url) throws Exception {
    HttpResponse<byte[]> res =
        http.send(
            HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(3)).GET().build(),
            HttpResponse.BodyHandlers.ofByteArray());
    if (res.statusCode() >= 300) {
      throw new IllegalStateException("Failed to download provider video HTTP " + res.statusCode());
    }
    return res.body();
  }

  private static String blankToNull(String s) {
    return s == null || s.isBlank() ? null : s;
  }

  private static String mapAvatarStatus(String status) {
    if (status == null) return "processing";
    String s = status.toLowerCase();
    if (s.contains("complete") || s.contains("ready") || s.equals("active") || s.equals("success")) {
      return "ready";
    }
    if (s.contains("fail") || s.contains("error")) return "failed";
    return "processing";
  }
}
