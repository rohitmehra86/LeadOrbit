package com.leadorbit.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.media.SupabaseStorageService;
import com.leadorbit.store.AiJobStore;
import com.leadorbit.store.AiJobStore.AiJob;
import com.leadorbit.store.AiUsageStore;
import com.leadorbit.store.CreativeAssetStore;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Completes video jobs from a durable raw Gemini checkpoint without FFmpeg (Free-tier safety mode).
 */
@Component
public class VideoRawCompletionService {

  private static final Logger log = LoggerFactory.getLogger(VideoRawCompletionService.class);

  private final AiJobStore jobs;
  private final SupabaseStorageService storage;
  private final CreativeAssetStore creatives;
  private final AiUsageStore usage;
  private final ObjectMapper mapper;

  public VideoRawCompletionService(
      AiJobStore jobs,
      SupabaseStorageService storage,
      CreativeAssetStore creatives,
      AiUsageStore usage,
      ObjectMapper mapper) {
    this.jobs = jobs;
    this.storage = storage;
    this.creatives = creatives;
    this.usage = usage;
    this.mapper = mapper;
  }

  public void completeFromCheckpoint(AiJob job, Map<String, Object> checkpoint, JsonNode input)
      throws Exception {
    ProcessMemoryDiagnostics.logStage("video-raw-complete-start-" + job.id());
    String rawPath = String.valueOf(checkpoint.getOrDefault("rawStoragePath", ""));
    if (rawPath.isBlank()) {
      throw StudioJobException.infra("rawStoragePath missing for raw-complete path");
    }
    String publicUrl =
        storage
            .createSignedUrlForOrg(job.orgId(), rawPath, 3600)
            .orElseThrow(
                () ->
                    StudioJobException.storage(
                        "Could not mint signed URL for raw Gemini video checkpoint"));

    String headline = input.path("headline").asText("Property video");
    String primary = input.path("primaryText").asText("");
    String propertyId = textOrNull(input, "propertyId");
    String campaignId = textOrNull(input, "campaignId");
    int durationSec =
        checkpoint.get("durationSec") instanceof Number n
            ? n.intValue()
            : input.path("durationSec").asInt(8);

    jobs.markProgress(job.id(), 92);
    String assetId = job.assetId();
    if (assetId == null || assetId.isBlank()) {
      Object existing = checkpoint.get("assetId");
      if (existing != null && !existing.toString().isBlank()) {
        assetId = existing.toString();
      }
    }
    if (assetId == null || assetId.isBlank()) {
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
              durationSec,
              "gemini-omni-raw",
              "video",
              rawPath);
      assetId = asset.id();
      jobs.attachAssetId(job.id(), assetId);
    }

    Map<String, Object> next = new LinkedHashMap<>(checkpoint);
    next.put("url", publicUrl);
    next.put("storagePath", rawPath);
    next.put("finalStoragePath", rawPath);
    next.put("assetId", assetId);
    next.put("compose", "skipped");
    next.put("composeSkipped", "AI_VIDEO_COMPOSE_ENABLED=false");
    next.put("videoKind", "raw");
    next.remove("composeLeaseOwner");
    next.remove("composeLeaseUntil");
    Map<String, Object> completed =
        VideoJobCheckpoint.withPhase(next, VideoPipelinePhase.COMPLETED, Instant.now());
    completed.put("phase", VideoPipelinePhase.COMPLETED.wire());

    if (!jobs.markCompleted(job.id(), mapper.writeValueAsString(completed))) {
      log.info("AI job {} already completed during raw-complete", job.id());
      return;
    }
    double estimatedCost =
        next.get("estimatedCostUsd") instanceof Number n ? n.doubleValue() : durationSec * 0.07;
    usage.recordExtended(
        job.orgId(),
        job.userId(),
        job.jobType(),
        "gemini",
        next.get("model") == null ? job.model() : String.valueOf(next.get("model")),
        0,
        0,
        0,
        1,
        campaignId,
        true,
        "video raw (compose disabled)",
        estimatedCost,
        null,
        "estimate",
        "usage-" + job.id());
    ProcessMemoryDiagnostics.logStage("video-raw-complete-done-" + job.id());
  }

  private static String textOrNull(JsonNode input, String field) {
    String v = input.path(field).asText("");
    return v == null || v.isBlank() ? null : v.trim();
  }
}
