package com.leadorbit.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.media.SupabaseStorageService;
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
  private final SupabaseStorageService storage;
  private final CreativeAssetStore creatives;
  private final AiUsageStore usage;
  private final ObjectMapper mapper;

  public AiJobProcessor(
      AiJobStore jobs,
      ProviderAiGateway gateway,
      SupabaseStorageService storage,
      CreativeAssetStore creatives,
      AiUsageStore usage,
      ObjectMapper mapper) {
    this.jobs = jobs;
    this.gateway = gateway;
    this.storage = storage;
    this.creatives = creatives;
    this.usage = usage;
    this.mapper = mapper;
  }

  @Scheduled(fixedDelayString = "${leadorbit.ai.jobs.poll-ms:3000}")
  public void poll() {
    List<AiJob> batch;
    try {
      batch = jobs.claimQueued(3);
    } catch (Exception e) {
      // Schema may be absent in unit-test H2 profiles — fail soft, retry next tick.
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
    jobs.markProgress(job.id(), 25);
    JsonNode input = mapper.readTree(job.inputJson() == null ? "{}" : job.inputJson());
    String prompt = input.path("prompt").asText("");
    String size = input.path("size").asText("1024x1024");
    String editInstruction = input.path("editInstruction").asText("");

    if ("image_edit".equals(job.jobType()) && !editInstruction.isBlank()) {
      prompt =
          "Edit this real-estate advertising visual. Instruction: "
              + editInstruction
              + ". Do not invent amenities. Preserve property identity. Base context: "
              + prompt;
    }

    jobs.markProgress(job.id(), 45);
    ProviderAiGateway.ImageOutcome image =
        gateway.generateImage(job.orgId(), job.userId(), job.provider(), job.model(), prompt, size);
    jobs.markProgress(job.id(), 70);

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
    if (publicUrl == null || publicUrl.isBlank()) {
      throw new IllegalStateException("No image URL after generation");
    }

    String assetId = job.assetId();
    if (assetId != null && !assetId.isBlank()) {
      var existing = creatives.find(job.orgId(), assetId);
      // Tenant check: find() already scopes by org_id — refuse cross-org asset ids.
      if (existing.isEmpty()) {
        throw new IllegalStateException("Asset not found for job organization");
      }
      var a = existing.get();
      if (!job.orgId().equals(a.orgId())) {
        throw new IllegalStateException("Cross-tenant asset update blocked");
      }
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
    result.put("revisedPrompt", image.revisedPrompt());
    result.put("provider", image.provider());
    result.put("model", image.model());
    result.put("assetId", assetId);
    jobs.markCompleted(job.id(), mapper.writeValueAsString(result));
    usage.recordExtended(
        job.orgId(),
        job.userId(),
        job.jobType(),
        image.provider(),
        image.model(),
        0,
        0,
        1,
        null,
        true,
        prompt,
        0.04);
  }
}
