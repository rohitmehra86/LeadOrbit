package com.leadorbit.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.ai.HeyGenClient;
import com.leadorbit.media.SupabaseStorageService;
import com.leadorbit.store.AiJobStore;
import com.leadorbit.store.AiJobStore.AiJob;
import com.leadorbit.store.AiUsageStore;
import com.leadorbit.store.CreativeAssetStore;
import com.leadorbit.store.HeyGenWebhookEventStore;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * HeyGen signed webhook endpoint (official HMAC-SHA256 {@code signature} header). Polling remains
 * the reliability fallback in {@code AiJobProcessor}. Never logs API keys or media URLs.
 */
@RestController
public class HeyGenWebhookController {

  private static final Logger log = LoggerFactory.getLogger(HeyGenWebhookController.class);

  private final String webhookSecret;
  private final ObjectMapper mapper;
  private final HeyGenWebhookEventStore events;
  private final AiJobStore jobs;
  private final HeyGenClient heygen;
  private final SupabaseStorageService storage;
  private final CreativeAssetStore creatives;
  private final AiUsageStore usage;

  public HeyGenWebhookController(
      @Value("${leadorbit.heygen.webhook-secret:}") String webhookSecret,
      ObjectMapper mapper,
      HeyGenWebhookEventStore events,
      AiJobStore jobs,
      HeyGenClient heygen,
      SupabaseStorageService storage,
      CreativeAssetStore creatives,
      AiUsageStore usage) {
    this.webhookSecret = webhookSecret == null ? "" : webhookSecret.trim();
    this.mapper = mapper;
    this.events = events;
    this.jobs = jobs;
    this.heygen = heygen;
    this.storage = storage;
    this.creatives = creatives;
    this.usage = usage;
  }

  @PostMapping(
      value = "/api/v1/webhooks/heygen",
      consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<String> receive(
      @RequestBody byte[] rawBody,
      @RequestHeader(value = "signature", required = false) String signature,
      @RequestHeader(value = "x-heygen-event-id", required = false) String eventId,
      @RequestHeader(value = "x-heygen-delivery-id", required = false) String deliveryId)
      throws Exception {
    if (webhookSecret.isBlank()) {
      log.warn("HeyGen webhook received but HEYGEN_WEBHOOK_SECRET is not configured");
      return ResponseEntity.status(503).body("webhook not configured");
    }
    if (signature == null || signature.isBlank()) {
      return ResponseEntity.badRequest().body("missing signature");
    }
    if (!verify(rawBody, signature)) {
      return ResponseEntity.status(401).body("bad signature");
    }
    if (eventId == null || eventId.isBlank()) {
      return ResponseEntity.badRequest().body("missing event id");
    }
    JsonNode root = mapper.readTree(rawBody);
    String eventType = root.path("event_type").asText("");
    JsonNode data = root.path("event_data");
    String callbackId = data.path("callback_id").asText("");
    String videoId = data.path("video_id").asText("");
    String url = data.path("url").asText("");

    Optional<AiJob> jobOpt = callbackId.isBlank() ? Optional.empty() : jobs.findAny(callbackId);
    String orgId = jobOpt.map(AiJob::orgId).orElse(null);
    String jobId = jobOpt.map(AiJob::id).orElse(null);

    boolean accepted =
        events.accept(
            eventId,
            deliveryId,
            eventType,
            orgId,
            jobId,
            mapper.writeValueAsString(Map.of("event_type", eventType, "video_id", videoId)));
    if (!accepted) {
      return ResponseEntity.ok("duplicate");
    }

    // Fast ACK path: process after accept. Failures must not invent success.
    try {
      if (jobOpt.isPresent()
          && ("avatar_video.success".equals(eventType) || "avatar_video.fail".equals(eventType))) {
        handleAvatarVideo(jobOpt.get(), eventType, videoId, url);
      } else {
        log.info("HeyGen webhook accepted type={} (no matching job callback)", eventType);
      }
    } catch (Exception e) {
      log.warn("HeyGen webhook processing error eventType={} jobPresent={}", eventType, jobOpt.isPresent());
      // Still 200 so HeyGen does not infinite-retry poison; polling fallback recovers.
    }
    return ResponseEntity.ok("ok");
  }

  private void handleAvatarVideo(AiJob job, String eventType, String videoId, String url)
      throws Exception {
    if ("completed".equals(job.status()) || "failed".equals(job.status())) {
      return;
    }
    if ("avatar_video.fail".equals(eventType)) {
      jobs.markFailed(job.id(), "HeyGen webhook: avatar_video.fail");
      return;
    }
    // Prefer authoritative API fetch over webhook URL (URL may expire).
    String videoUrl = url;
    if (heygen.configured() && videoId != null && !videoId.isBlank()) {
      var status = heygen.getVideoStatus(videoId);
      if (status.videoUrl() != null && !status.videoUrl().isBlank()) {
        videoUrl = status.videoUrl();
      }
    }
    if (videoUrl == null || videoUrl.isBlank()) {
      jobs.markFailed(job.id(), "HeyGen webhook success without video URL");
      return;
    }
    String publicUrl = videoUrl;
    String storagePath = null;
    if (storage.configured()) {
      byte[] bytes =
          java.net.http.HttpClient.newHttpClient()
              .send(
                  java.net.http.HttpRequest.newBuilder(java.net.URI.create(videoUrl))
                      .timeout(java.time.Duration.ofMinutes(3))
                      .GET()
                      .build(),
                  java.net.http.HttpResponse.BodyHandlers.ofByteArray())
              .body();
      var uploaded =
          storage.upload(job.orgId(), "ai-videos", "heygen-" + job.id() + ".mp4", "video/mp4", bytes);
      if (uploaded.ok() && uploaded.publicUrl() != null) {
        publicUrl = uploaded.publicUrl();
        storagePath = uploaded.path();
      }
    }
    JsonNode input = mapper.readTree(job.inputJson() == null ? "{}" : job.inputJson());
    var asset =
        creatives.createVideo(
            job.orgId(),
            job.userId(),
            input.path("campaignId").asText(null),
            input.path("propertyId").asText(null),
            "HeyGen presenter",
            "instagram_reels",
            input.path("script").asText(""),
            "Presenter",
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
    result.put("videoId", videoId);
    result.put("assetId", asset.id());
    result.put("provider", "heygen");
    result.put("via", "webhook");
    if (!jobs.markCompleted(job.id(), mapper.writeValueAsString(result))) {
      log.info("HeyGen webhook skipped complete — job already finished jobIdPresent={}", true);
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
        input.path("campaignId").asText(null),
        true,
        "webhook",
        0.5,
        null,
        "estimate",
        "usage-" + job.id());
  }

  private boolean verify(byte[] rawBody, String signatureHex) throws Exception {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    byte[] expected = mac.doFinal(rawBody);
    byte[] provided;
    try {
      provided = HexFormat.of().parseHex(signatureHex.trim());
    } catch (Exception e) {
      return false;
    }
    return MessageDigest.isEqual(expected, provided);
  }
}
