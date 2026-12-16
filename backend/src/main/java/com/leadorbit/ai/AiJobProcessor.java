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
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class AiJobProcessor {

  private static final Logger log = LoggerFactory.getLogger(AiJobProcessor.class);

  private final AiJobStore jobs;
  private final ProviderAiGateway gateway;
  private final GeminiVideoClient geminiVideo;
  private final HeyGenClient heygen;
  private final FfmpegVideoComposer composer;
  private final SupabaseStorageService storage;
  private final CreativeAssetStore creatives;
  private final AiCreatorStore creators;
  private final AiUsageStore usage;
  private final VideoComposeWorker composeWorker;
  private final VideoRawCompletionService rawCompletion;
  private final ObjectMapper mapper;
  private final boolean videoComposeEnabled;
  private final int maxRawMb;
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
      VideoComposeWorker composeWorker,
      VideoRawCompletionService rawCompletion,
      ObjectMapper mapper,
      @Value("${leadorbit.ai.compose.enabled:false}") boolean videoComposeEnabled,
      @Value("${leadorbit.ai.compose.max-raw-mb:12}") int maxRawMb) {
    this.jobs = jobs;
    this.gateway = gateway;
    this.geminiVideo = geminiVideo;
    this.heygen = heygen;
    this.composer = composer;
    this.storage = storage;
    this.creatives = creatives;
    this.creators = creators;
    this.usage = usage;
    this.composeWorker = composeWorker;
    this.rawCompletion = rawCompletion;
    this.mapper = mapper;
    this.videoComposeEnabled = videoComposeEnabled;
    this.maxRawMb = Math.max(1, Math.min(40, maxRawMb));
  }

  @Scheduled(fixedDelayString = "${leadorbit.ai.jobs.poll-ms:3000}")
  public void poll() {
    List<AiJob> batch;
    try {
      jobs.recoverStuckProcessing(java.time.Duration.ofMinutes(30));
      batch = jobs.claimQueued(3);
    } catch (Exception e) {
      log.debug("AI job poll skipped: {}", e.getMessage());
      return;
    }
    for (AiJob job : batch) {
      try {
        process(job);
      } catch (StudioJobException.AwaitingProvider awaiting) {
        log.info("AI job {} awaiting provider: {}", job.id(), awaiting.getMessage());
        jobs.requeueAwaitingProvider(job.id());
      } catch (Exception e) {
        String raw =
            e instanceof org.springframework.web.server.ResponseStatusException rse
                    && rse.getReason() != null
                    && !rse.getReason().isBlank()
                ? rse.getReason()
                : (e.getMessage() == null ? "Job failed" : e.getMessage());
        StudioJobErrorKind kind = StudioJobErrorKind.classify(e);
        String safe =
            "[" + kind.wire() + "] " + com.leadorbit.web.ErrorSanitizer.sanitize(raw);
        log.warn("AI job {} failed: {}", job.id(), safe);
        // If generation already checkpointed raw video, hand off to compose instead of failing.
        try {
          var latest = jobs.findAny(job.id()).orElse(job);
          JsonNode rj =
              mapper.readTree(
                  latest.resultJson() == null || latest.resultJson().isBlank()
                      ? "{}"
                      : latest.resultJson());
          if (VideoJobCheckpoint.hasRawVideo(rj) && "video_generate".equals(job.jobType())) {
            composeWorker.enqueue(job.id());
            continue;
          }
        } catch (Exception ignored) {
        }
        jobs.markFailed(job.id(), safe);
        if ("avatar_create".equals(job.jobType())) {
          markCreatorFailedFromJob(job, safe);
        }
        usage.recordExtended(
            job.orgId(),
            job.userId(),
            job.jobType(),
            job.provider(),
            job.model(),
            0,
            0,
            0,
            0,
            null,
            false,
            safe,
            null,
            null,
            null,
            "usage-fail-" + job.id() + "-" + job.attempts());
      }
    }
  }

  /** Keeps pending creators from looking "in progress" after a terminal HeyGen failure. */
  private void markCreatorFailedFromJob(AiJob job, String safeError) {
    try {
      JsonNode input = mapper.readTree(job.inputJson() == null ? "{}" : job.inputJson());
      String creatorId = input.path("creatorId").asText("");
      if (creatorId.isBlank()) {
        return;
      }
      var creator = creators.find(job.orgId(), creatorId).orElse(null);
      if (creator == null || "revoked".equals(creator.status()) || "ready".equals(creator.status())) {
        return;
      }
      creators.markProvider(
          job.orgId(),
          creatorId,
          creator.providerAvatarId(),
          "failed",
          safeError.length() > 500 ? safeError.substring(0, 500) : safeError);
    } catch (Exception e) {
      log.debug("Could not mark creator failed for job {}: {}", job.id(), e.getMessage());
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
      if (!storage.configured()) {
        throw new IllegalStateException(
            "Generated image bytes available but Supabase Storage is not configured");
      }
      var uploaded =
          storage.upload(
              job.orgId(),
              "ai-images",
              "gen-" + job.id() + ".png",
              image.contentType() == null ? "image/png" : image.contentType(),
              image.bytes());
      if (!uploaded.ok()
          || uploaded.publicUrl() == null
          || uploaded.publicUrl().isBlank()) {
        throw new IllegalStateException(
            "Storage upload failed: " + (uploaded.error() == null ? "unknown" : uploaded.error()));
      }
      publicUrl =
          uploaded.signedUrl() != null && !uploaded.signedUrl().isBlank()
              ? uploaded.signedUrl()
              : uploaded.publicUrl();
      storagePath = uploaded.path();
    }

    jobs.markProgress(job.id(), 70);
    if (publicUrl == null || publicUrl.isBlank()) {
      throw new IllegalStateException("No image URL after generation");
    }

    String assetId = job.assetId();
    String propertyId = textOrNull(input, "propertyId");
    String campaignId = textOrNull(input, "campaignId");
    String placement = input.path("placement").asText("facebook_feed");
    String headline = input.path("headline").asText("AI generated image");
    String primaryText = input.path("primaryText").asText("");
    String name =
        input.path("name").asText("").isBlank()
            ? ("Studio image · " + job.id().substring(0, Math.min(8, job.id().length())))
            : input.path("name").asText();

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
      if (storagePath != null && !storagePath.isBlank()) {
        creatives.attachMediaStoragePath(job.orgId(), assetId, storagePath);
      }
    } else {
      // Match video jobs: always persist a library asset so overview/library/preview work.
      var created =
          creatives.create(
              job.orgId(),
              job.userId(),
              campaignId,
              propertyId,
              name,
              placement,
              primaryText,
              headline,
              "",
              "LEARN_MORE",
              publicUrl,
              storagePath,
              isEdit ? "studio-ai-edit" : "studio-ai");
      assetId = created.id();
      jobs.attachAssetId(job.id(), assetId);
    }

    Map<String, Object> result = new LinkedHashMap<>();
    result.put("url", publicUrl);
    result.put("storagePath", storagePath);
    result.put("provider", usedProvider);
    result.put("model", model);
    result.put("assetId", assetId);
    result.put("mode", isEdit ? "edit" : "generate");
    if (!jobs.markCompleted(job.id(), mapper.writeValueAsString(result))) {
      log.info("AI job {} already completed (skipping image usage write)", job.id());
      return;
    }
    usage.recordExtended(
        job.orgId(),
        job.userId(),
        job.jobType(),
        usedProvider,
        model,
        0,
        0,
        1,
        0,
        campaignId,
        true,
        "image job",
        cost,
        null,
        "estimate",
        "usage-" + job.id());
  }

  private static String textOrNull(JsonNode input, String field) {
    String v = input.path(field).asText("");
    return v == null || v.isBlank() ? null : v.trim();
  }

  private void processVideo(AiJob job) throws Exception {
    JsonNode prior =
        mapper.readTree(job.resultJson() == null || job.resultJson().isBlank() ? "{}" : job.resultJson());
    Map<String, Object> checkpoint = VideoJobCheckpoint.baseFrom(prior);
    JsonNode input = mapper.readTree(job.inputJson() == null ? "{}" : job.inputJson());

    // Restart recovery: only skip Gemini when raw bytes were durably persisted.
    if (VideoJobCheckpoint.hasRawVideo(prior)) {
      if (!videoComposeEnabled) {
        rawCompletion.completeFromCheckpoint(job, checkpoint, input);
        return;
      }
      Map<String, Object> handoff =
          VideoJobCheckpoint.withPhase(checkpoint, VideoPipelinePhase.COMPOSING, Instant.now());
      jobs.markProgressResult(
          job.id(),
          VideoPipelinePhase.COMPOSING.defaultProgress(),
          mapper.writeValueAsString(handoff));
      if (!composeWorker.enqueue(job.id())) {
        log.info(
            "AI job {} compose handoff deferred (worker shutting down or busy) — reclaim will retry",
            job.id());
      }
      return;
    }

    String prompt = input.path("prompt").asText("");
    if (prompt.isBlank()) {
      prompt = input.path("script").asText("");
    }
    int duration = input.path("durationSec").asInt(8);
    String aspect = input.path("aspectRatio").asText("9:16");
    String campaignId = input.path("campaignId").asText(null);
    String referenceImageUrl = input.path("referenceImageUrl").asText("");
    if (referenceImageUrl.isBlank()) {
      referenceImageUrl = input.path("imageUrl").asText("");
    }

    if (!geminiVideo.configured()) {
      throw StudioJobException.provider(
          "GEMINI_API_KEY not configured — refusing to invent a completed video");
    }
    if (!storage.configured()) {
      throw StudioJobException.storage(
          "Supabase Storage is required to persist Gemini videos — configure SUPABASE_SERVICE_ROLE_KEY");
    }

    ProcessMemoryDiagnostics.logStage("video-generate-start-" + job.id());
    checkpoint.put("phase", VideoPipelinePhase.GENERATING.wire());
    jobs.markProgressResult(
        job.id(),
        VideoPipelinePhase.GENERATING.defaultProgress(),
        mapper.writeValueAsString(
            VideoJobCheckpoint.withPhase(checkpoint, VideoPipelinePhase.GENERATING, Instant.now())));

    GeminiVideoClient.GeminiVideo video;
    try {
      video =
          geminiVideo.generateVideo(
              prompt,
              duration,
              aspect,
              referenceImageUrl.isBlank() ? null : referenceImageUrl,
              pct ->
                  jobs.markProgress(job.id(), VideoPipelinePhase.generatingProgress(pct)));
    } catch (Exception e) {
      throw StudioJobException.provider(
          e.getMessage() == null ? "Gemini video generation failed" : e.getMessage());
    }

    long maxBytes = maxRawMb * 1024L * 1024L;
    if (video.bytes() == null || video.bytes().length == 0) {
      throw StudioJobException.provider("Gemini returned empty video bytes");
    }
    if (video.bytes().length > maxBytes) {
      throw StudioJobException.storage(
          "Raw Gemini video exceeds Free-tier limit of "
              + maxRawMb
              + "MB (got "
              + (video.bytes().length / (1024 * 1024))
              + "MB) — refuse to buffer for composition on this host");
    }
    ProcessMemoryDiagnostics.logStage(
        "video-generate-bytes-" + job.id() + "-mb-" + (video.bytes().length / (1024 * 1024)));

    // Durable raw checkpoint BEFORE compose — recovery must never re-bill Gemini.
    var rawUploaded =
        storage.uploadFixed(
            job.orgId(),
            VideoJobCheckpoint.RAW_FOLDER,
            VideoJobCheckpoint.rawObjectName(job.id()),
            "video/mp4",
            video.bytes());
    if (!rawUploaded.ok() || rawUploaded.path() == null || rawUploaded.path().isBlank()) {
      throw StudioJobException.storage(
          "Supabase upload failed for raw Gemini video: " + rawUploaded.error());
    }

    checkpoint.put("rawStoragePath", rawUploaded.path());
    checkpoint.put("durationSec", video.durationSec());
    checkpoint.put("provider", "gemini");
    checkpoint.put("model", video.model());
    checkpoint.put("interactionId", video.interactionId());
    checkpoint.put("estimatedCostUsd", video.durationSec() * 0.07);
    checkpoint.put("costSource", "estimate");
    if (campaignId != null && !campaignId.isBlank()) {
      checkpoint.put("campaignId", campaignId);
    }

    // Free-tier safety: skip FFmpeg; publish raw video as the library asset.
    if (!videoComposeEnabled) {
      rawCompletion.completeFromCheckpoint(job, checkpoint, input);
      return;
    }

    Map<String, Object> handoff =
        VideoJobCheckpoint.withPhase(checkpoint, VideoPipelinePhase.COMPOSING, Instant.now());
    jobs.markProgressResult(
        job.id(),
        VideoPipelinePhase.COMPOSING.defaultProgress(),
        mapper.writeValueAsString(handoff));

    if (!composeWorker.enqueue(job.id())) {
      log.info(
          "AI job {} queued for compose reclaim (worker unavailable at handoff)", job.id());
    }
  }

  private void processCompose(AiJob job) throws Exception {
    if (!videoComposeEnabled) {
      throw StudioJobException.infra(
          "FFmpeg composition disabled on this host (AI_VIDEO_COMPOSE_ENABLED=false) — "
              + "upload raw footage via video_generate or enable compose on a larger instance");
    }
    JsonNode prior =
        mapper.readTree(job.resultJson() == null || job.resultJson().isBlank() ? "{}" : job.resultJson());
    if (VideoJobCheckpoint.hasRawVideo(prior)
        || VideoPipelinePhase.COMPOSING.wire().equals(VideoJobCheckpoint.phaseOf(prior))
        || VideoPipelinePhase.UPLOADING.wire().equals(VideoJobCheckpoint.phaseOf(prior))) {
      Map<String, Object> handoff =
          VideoJobCheckpoint.withPhase(
              VideoJobCheckpoint.baseFrom(prior),
              VideoPipelinePhase.COMPOSING,
              Instant.now());
      jobs.markProgressResult(
          job.id(),
          VideoPipelinePhase.COMPOSING.defaultProgress(),
          mapper.writeValueAsString(handoff));
      composeWorker.enqueue(job.id());
      return;
    }

    jobs.markProgress(job.id(), 15);
    if (!composer.available()) {
      throw StudioJobException.ffmpeg("ffmpeg not available for video composition");
    }
    if (!storage.configured()) {
      throw StudioJobException.storage("Supabase Storage required to persist composed videos");
    }
    JsonNode input = mapper.readTree(job.inputJson() == null ? "{}" : job.inputJson());
    String baseUrl = input.path("baseVideoUrl").asText("");
    if (baseUrl.isBlank()) {
      throw StudioJobException.provider("baseVideoUrl is required for video_compose");
    }

    // Checkpoint base URL into durable raw storage, then hand off to compose worker.
    Map<String, Object> checkpoint = VideoJobCheckpoint.baseFrom(prior);
    checkpoint.put("baseVideoUrl", baseUrl);
    Map<String, Object> handoff =
        VideoJobCheckpoint.withPhase(
            checkpoint, VideoPipelinePhase.COMPOSING, java.time.Instant.now());
    // Worker downloads baseVideoUrl and writes rawStoragePath on first run.
    jobs.markProgressResult(
        job.id(),
        VideoPipelinePhase.COMPOSING.defaultProgress(),
        mapper.writeValueAsString(handoff));
    composeWorker.enqueue(job.id());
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

    // Never start a second paid HeyGen create on crash/retry. Prefer checkpoints in order:
    // 1) job.resultJson.providerAvatarId  2) creator.providerAvatarId already on the row.
    String avatarId = readCheckpointAvatarId(job);
    if (avatarId == null || avatarId.isBlank()) {
      if (creator.providerAvatarId() != null && !creator.providerAvatarId().isBlank()) {
        avatarId = creator.providerAvatarId();
        log.info("AI job {} reusing creator providerAvatarId (no new HeyGen create)", job.id());
      }
    } else {
      log.info("AI job {} reusing checkpointed HeyGen avatar id (no new create)", job.id());
    }

    String status;
    String mapped;
    if (avatarId != null && !avatarId.isBlank()) {
      // Reconcile uncertain prior outcomes before any create.
      var existing = heygen.getPhotoAvatar(avatarId);
      status = existing.status();
      mapped = mapAvatarStatus(status);
      if (existing.avatarId() != null && !existing.avatarId().isBlank()) {
        avatarId = existing.avatarId();
      }
      if ("failed".equals(mapped)) {
        throw new IllegalStateException("HeyGen avatar provisioning previously failed: " + status);
      }
    } else {
      var created = heygen.createPhotoAvatar(creator.displayName(), imageUrl);
      status = created.status();
      avatarId = created.avatarId();
      mapped = mapAvatarStatus(status);
      // Persist provider id immediately so a crash mid-poll does not create another avatar.
      Map<String, Object> partial = new LinkedHashMap<>();
      partial.put("creatorId", creatorId);
      partial.put("providerAvatarId", avatarId);
      partial.put("status", mapped);
      partial.put("phase", "polling");
      partial.put("provider", "heygen");
      jobs.markPartialResult(job.id(), mapper.writeValueAsString(partial));
      creators.markProvider(job.orgId(), creatorId, avatarId, mapped, null);
    }

    // Photo avatar create returns an id usable for video; poll when status is not terminal.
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
    result.put("provider", "heygen");
    if (!jobs.markCompleted(job.id(), mapper.writeValueAsString(result))) {
      log.info("AI job {} already completed during avatar create", job.id());
      return;
    }
    usage.recordExtended(
        job.orgId(),
        job.userId(),
        job.jobType(),
        "heygen",
        "photo_avatar",
        0,
        0,
        0,
        0,
        null,
        true,
        "avatar create",
        0.1,
        null,
        "estimate",
        "usage-" + job.id());
  }

  /** Reads a mid-flight HeyGen avatar id from job.resultJson without inventing success. */
  private String readCheckpointAvatarId(AiJob job) {
    if (job.resultJson() == null || job.resultJson().isBlank()) {
      return null;
    }
    try {
      String id = mapper.readTree(job.resultJson()).path("providerAvatarId").asText(null);
      return id == null || id.isBlank() ? null : id;
    } catch (Exception e) {
      return null;
    }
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
    String voiceId = input.path("voiceId").asText("");
    if (voiceId == null || voiceId.isBlank()) {
      voiceId = creator.voiceId();
    }
    if (voiceId == null || voiceId.isBlank()) {
      throw StudioJobException.provider(
          "voice_id is required: this photo avatar has no default voice. "
              + "Pick a HeyGen voice on the creator and generate again.");
    }
    jobs.markProgress(job.id(), 35);

    // Reuse an in-flight HeyGen video id on crash recovery — never start a second paid render.
    String existingVideoId = null;
    if (job.resultJson() != null && !job.resultJson().isBlank()) {
      existingVideoId = mapper.readTree(job.resultJson()).path("videoId").asText(null);
      if (existingVideoId != null && existingVideoId.isBlank()) {
        existingVideoId = null;
      }
    }
    HeyGenClient.VideoResult started;
    if (existingVideoId != null) {
      started = heygen.getVideoStatus(existingVideoId);
    } else {
      // callback_id = job id so signed webhooks can complete without a second paid render.
      started =
          heygen.generateAvatarVideo(
              creator.providerAvatarId(),
              script,
              voiceId,
              aspect,
              null,
              job.id());
      Map<String, Object> partial = new LinkedHashMap<>();
      partial.put("videoId", started.videoId());
      partial.put("phase", "polling");
      partial.put("provider", "heygen");
      jobs.markPartialResult(job.id(), mapper.writeValueAsString(partial));
    }

    HeyGenClient.VideoResult latest = started;
    // ~8 minutes per worker claim; soft-requeue if HeyGen needs longer (videoId is checkpointed).
    for (int i = 0; i < 120; i++) {
      // Webhook may finish the job while we poll — stop without creating a duplicate asset.
      var live = jobs.findAny(job.id()).orElse(job);
      if ("completed".equals(live.status()) || "failed".equals(live.status())) {
        log.info("AI job {} finished via webhook during poll", job.id());
        return;
      }
      jobs.markProgress(job.id(), Math.min(85, 40 + (i / 2)));
      Thread.sleep(4000);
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
      Map<String, Object> waiting = new LinkedHashMap<>();
      waiting.put("videoId", started.videoId());
      waiting.put("phase", "awaiting_provider");
      waiting.put("provider", "heygen");
      jobs.markPartialResult(job.id(), mapper.writeValueAsString(waiting));
      throw new StudioJobException.AwaitingProvider(
          "HeyGen is still rendering videoId " + started.videoId());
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
            "presenter_video",
            storagePath);
    Map<String, Object> result = new LinkedHashMap<>();
    result.put("url", publicUrl);
    result.put("storagePath", storagePath);
    result.put("videoId", started.videoId());
    result.put("assetId", asset.id());
    result.put("provider", "heygen");
    result.put("via", "poll");
    if (!jobs.markCompleted(job.id(), mapper.writeValueAsString(result))) {
      log.info("AI job {} already completed (webhook won the race)", job.id());
      return;
    }
    usage.recordExtended(
        job.orgId(),
        job.userId(),
        job.jobType(),
        "heygen",
        "avatar_video",
        0,
        0,
        0,
        1,
        campaignId,
        true,
        "avatar video",
        0.5,
        null,
        "estimate",
        "usage-" + job.id());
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
