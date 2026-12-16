package com.leadorbit.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.media.FfmpegVideoComposer;
import com.leadorbit.media.SupabaseStorageService;
import com.leadorbit.store.AiJobStore;
import com.leadorbit.store.AiJobStore.AiJob;
import com.leadorbit.store.AiUsageStore;
import com.leadorbit.store.CreativeAssetStore;
import com.leadorbit.web.ErrorSanitizer;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Dedicated background worker for FFmpeg composition + final upload.
 *
 * <p>Runs off the AI job scheduler thread with controlled concurrency so long FFmpeg work cannot
 * stall queued Gemini/image jobs or starve the Render web process. Durable checkpoints in {@code
 * result_json} allow restart recovery without repeating Gemini generation.
 */
@Component
public class VideoComposeWorker {

  private static final Logger log = LoggerFactory.getLogger(VideoComposeWorker.class);
  private static final Set<String> COMPOSE_VIDEO_TYPES =
      Set.of("promo", "short_ad", "reels", "walkthrough", "cinematic", "voiceover");
  private static final Duration LEASE_TTL = Duration.ofMinutes(3);

  private final AiJobStore jobs;
  private final FfmpegVideoComposer composer;
  private final SupabaseStorageService storage;
  private final CreativeAssetStore creatives;
  private final AiUsageStore usage;
  private final VideoRawCompletionService rawCompletion;
  private final ObjectMapper mapper;
  private final int concurrency;
  private final long heartbeatMs;
  private final boolean composeEnabled;
  private final String workerId = "vcw-" + UUID.randomUUID().toString().substring(0, 8);

  private final Semaphore slots;
  private final ExecutorService executor;
  private final Set<String> inFlight = ConcurrentHashMap.newKeySet();
  private final AtomicBoolean accepting = new AtomicBoolean(true);
  private final ConcurrentHashMap<String, AtomicBoolean> cancelFlags = new ConcurrentHashMap<>();

  public VideoComposeWorker(
      AiJobStore jobs,
      FfmpegVideoComposer composer,
      SupabaseStorageService storage,
      CreativeAssetStore creatives,
      AiUsageStore usage,
      VideoRawCompletionService rawCompletion,
      ObjectMapper mapper,
      @Value("${leadorbit.ai.compose.concurrency:1}") int concurrency,
      @Value("${leadorbit.ai.compose.heartbeat-ms:10000}") long heartbeatMs,
      @Value("${leadorbit.ai.compose.enabled:false}") boolean composeEnabled) {
    this.jobs = jobs;
    this.composer = composer;
    this.storage = storage;
    this.creatives = creatives;
    this.usage = usage;
    this.rawCompletion = rawCompletion;
    this.mapper = mapper;
    this.composeEnabled = composeEnabled;
    // 0 disables local compose (web instance defers to a dedicated Render Background Worker).
    // When AI_VIDEO_COMPOSE_ENABLED=false we still reclaim to raw-complete stuck composing jobs.
    this.concurrency = Math.max(0, Math.min(4, concurrency));
    this.heartbeatMs = Math.max(2_000L, heartbeatMs);
    this.slots = new Semaphore(Math.max(1, Math.max(this.concurrency, 1)));
    this.executor =
        this.concurrency == 0 && composeEnabled
            ? Executors.newSingleThreadExecutor(
                r -> {
                  Thread t = new Thread(r, "video-compose-worker-disabled");
                  t.setDaemon(true);
                  return t;
                })
            : Executors.newFixedThreadPool(
                Math.max(1, this.concurrency == 0 ? 1 : this.concurrency),
                r -> {
                  Thread t = new Thread(r, "video-compose-worker");
                  t.setDaemon(true);
                  return t;
                });
  }

  /** Enqueue a job that already has a durable raw (or base) checkpoint. Non-blocking. */
  public boolean enqueue(String jobId) {
    if (jobId == null || jobId.isBlank()) {
      return false;
    }
    if (!composeEnabled) {
      // Still accept so stuck composing jobs can raw-complete on Free hosts.
      return submit(jobId);
    }
    if (concurrency == 0) {
      log.debug("Compose worker disabled (concurrency=0); job {} left for dedicated worker reclaim", jobId);
      return false;
    }
    if (!accepting.get()) {
      log.info("Compose worker rejecting enqueue for {} (shutting down)", jobId);
      return false;
    }
    return submit(jobId);
  }

  @Scheduled(fixedDelayString = "${leadorbit.ai.compose.poll-ms:4000}")
  public void reclaim() {
    if (!accepting.get()) {
      return;
    }
    if (composeEnabled && concurrency == 0) {
      return;
    }
    try {
      for (AiJob job : jobs.listVideoComposeCandidates(concurrency * 2)) {
        if (!accepting.get()) {
          return;
        }
        if (inFlight.contains(job.id())) {
          continue;
        }
        if (!leaseAvailable(job)) {
          continue;
        }
        submit(job.id());
      }
    } catch (Exception e) {
      log.debug("Compose reclaim skipped: {}", e.getMessage());
    }
  }

  private boolean submit(String jobId) {
    if (!inFlight.add(jobId)) {
      return false;
    }
    if (!accepting.get()) {
      inFlight.remove(jobId);
      return false;
    }
    executor.execute(
        () -> {
          boolean permit = false;
          try {
            permit = slots.tryAcquire(30, TimeUnit.SECONDS);
            if (!permit) {
              log.warn("Compose slot unavailable for {}", jobId);
              return;
            }
            if (!accepting.get()) {
              return;
            }
            runJob(jobId);
          } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
          } catch (Exception e) {
            log.warn("Compose worker unexpected error for {}: {}", jobId, e.toString());
          } finally {
            if (permit) {
              slots.release();
            }
            inFlight.remove(jobId);
            cancelFlags.remove(jobId);
          }
        });
    return true;
  }

  void runJob(String jobId) {
    AiJob job = jobs.findAny(jobId).orElse(null);
    if (job == null || !"processing".equals(job.status())) {
      return;
    }
    AtomicBoolean cancelled = new AtomicBoolean(false);
    cancelFlags.put(jobId, cancelled);
    final Object checkpointLock = new Object();
    Map<String, Object> checkpoint = new LinkedHashMap<>();
    try {
      JsonNode prior =
          mapper.readTree(job.resultJson() == null || job.resultJson().isBlank() ? "{}" : job.resultJson());
      checkpoint.putAll(VideoJobCheckpoint.baseFrom(prior));

      // Idempotent short-circuit before taking the lease.
      if (VideoJobCheckpoint.hasFinalVideo(prior)
          && job.assetId() != null
          && !job.assetId().isBlank()) {
        completeFromExisting(job, checkpoint, prior);
        return;
      }

      if (!tryAcquireLease(
          job, checkpoint, VideoPipelinePhase.COMPOSING, VideoPipelinePhase.COMPOSING.defaultProgress())) {
        log.debug("Skipping {} — compose lease held by another worker", jobId);
        return;
      }
      // Refresh job snapshot after lease win.
      job = jobs.findAny(jobId).orElse(job);
      prior =
          mapper.readTree(job.resultJson() == null || job.resultJson().isBlank() ? "{}" : job.resultJson());

      JsonNode input = mapper.readTree(job.inputJson() == null ? "{}" : job.inputJson());
      boolean videoComposeJob = "video_compose".equals(job.jobType());

      // Free-tier safety: never invoke FFmpeg; finish from durable raw checkpoint.
      if (!composeEnabled) {
        if (!VideoJobCheckpoint.hasRawVideo(prior)
            && VideoJobCheckpoint.rawStoragePath(prior).isBlank()) {
          throw StudioJobException.infra(
              "Compose disabled and no rawStoragePath — cannot complete without FFmpeg");
        }
        ProcessMemoryDiagnostics.logStage("compose-worker-raw-complete-" + jobId);
        rawCompletion.completeFromCheckpoint(job, checkpoint, input);
        return;
      }

      java.nio.file.Path workDir = java.nio.file.Files.createTempDirectory("lo-vcw-");
      java.nio.file.Path baseFile = workDir.resolve("base.mp4");
      try {
        loadBaseFile(job, input, prior, checkpoint, checkpointLock, videoComposeJob, baseFile);
        if (cancelled.get() || !accepting.get()) {
          log.info("Compose aborted before FFmpeg for {} (shutdown)", jobId);
          return;
        }

        String headline = input.path("headline").asText("Property video");
        String primary = input.path("primaryText").asText("");
        String ctaText = input.path("ctaText").asText("Learn more");
        String aspect = input.path("aspectRatio").asText(videoComposeJob ? "9:16" : "9:16");
        String logoUrl = input.path("logoUrl").asText("");
        String musicUrl = input.path("musicUrl").asText("");
        String avatarVideoUrl = input.path("avatarVideoUrl").asText("");
        String videoType = input.path("videoType").asText("short_ad");
        String propertyId = textOrNull(input, "propertyId");
        String campaignId = textOrNull(input, "campaignId");

        boolean shouldCompose =
            videoComposeJob
                || COMPOSE_VIDEO_TYPES.contains(videoType)
                || input.path("compose").asBoolean(false)
                || !logoUrl.isBlank()
                || !musicUrl.isBlank()
                || !avatarVideoUrl.isBlank();

        java.nio.file.Path uploadFile = baseFile;
        String composeSummary = null;
        FfmpegVideoComposer.ComposeFileResult composedFile = null;
        if (shouldCompose && composer.available()) {
          AtomicInteger tick = new AtomicInteger(0);
          Thread heartbeat =
              Thread.ofVirtual()
                  .name("compose-heartbeat-" + jobId)
                  .start(
                      () -> {
                        while (!cancelled.get() && accepting.get() && inFlight.contains(jobId)) {
                          try {
                            Thread.sleep(heartbeatMs);
                          } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return;
                          }
                          if (cancelled.get() || !accepting.get()) {
                            return;
                          }
                          int progress = VideoPipelinePhase.composingProgress(tick.getAndIncrement());
                          try {
                            synchronized (checkpointLock) {
                              writeLease(
                                  jobId, checkpoint, VideoPipelinePhase.COMPOSING, progress);
                            }
                          } catch (Exception e) {
                            log.debug("Heartbeat failed for {}: {}", jobId, e.getMessage());
                            return;
                          }
                        }
                      });
          try {
            ProcessMemoryDiagnostics.logStage("compose-ffmpeg-start-" + jobId);
            composedFile =
                composer.composeToFile(
                    new FfmpegVideoComposer.ComposeRequest(
                        null,
                        null,
                        baseFile,
                        avatarVideoUrl.isBlank() ? null : avatarVideoUrl,
                        logoUrl.isBlank() ? null : logoUrl,
                        musicUrl.isBlank() ? null : musicUrl,
                        headline,
                        ctaText,
                        aspect,
                        0,
                        0),
                    cancelled);
            uploadFile = composedFile.outputFile();
            composeSummary = composedFile.filterSummary();
            checkpoint.put("compose", composeSummary);
            ProcessMemoryDiagnostics.logStage("compose-ffmpeg-done-" + jobId);
          } catch (Exception e) {
            if (cancelled.get() || !accepting.get()) {
              log.info("Compose cancelled for {} during FFmpeg (state left for recovery)", jobId);
              return;
            }
            throw StudioJobException.ffmpeg(
                e.getMessage() == null ? "FFmpeg composition failed" : e.getMessage(), e);
          } finally {
            cancelled.set(true);
            heartbeat.interrupt();
          }
        } else if (shouldCompose && !composer.available()) {
          checkpoint.put("composeSkipped", "ffmpeg_unavailable");
        }

        if (!accepting.get()) {
          log.info("Compose aborted before upload for {} (shutdown)", jobId);
          return;
        }

        synchronized (checkpointLock) {
          writeLease(
              jobId,
              checkpoint,
              VideoPipelinePhase.UPLOADING,
              VideoPipelinePhase.UPLOADING.defaultProgress());
        }
        if (!storage.configured()) {
          throw StudioJobException.storage("Supabase Storage required to persist composed videos");
        }

        ProcessMemoryDiagnostics.logStage("compose-upload-start-" + jobId);
        var uploaded =
            storage.uploadFixedFromFile(
                job.orgId(),
                VideoJobCheckpoint.FINAL_FOLDER,
                VideoJobCheckpoint.finalObjectName(job.id()),
                "video/mp4",
                uploadFile);
        if (composedFile != null) {
          composedFile.close();
          composedFile = null;
        }
        if (!uploaded.ok() || uploaded.publicUrl() == null || uploaded.publicUrl().isBlank()) {
          throw StudioJobException.storage(
              "Supabase upload failed for composed video: " + uploaded.error());
        }
        String publicUrl =
            uploaded.signedUrl() != null && !uploaded.signedUrl().isBlank()
                ? uploaded.signedUrl()
                : uploaded.publicUrl();

        checkpoint.put("url", publicUrl);
        checkpoint.put("storagePath", uploaded.path());
        checkpoint.put("finalStoragePath", uploaded.path());
        checkpoint.put("videoKind", composeSummary != null ? "composed" : "raw");
        checkpoint.put("provider", job.provider() == null ? "gemini" : job.provider());
        if (!checkpoint.containsKey("model") && job.model() != null) {
          checkpoint.put("model", job.model());
        }

        int durationSec =
            checkpoint.get("durationSec") instanceof Number n
                ? n.intValue()
                : input.path("durationSec").asInt(8);

        String assetId = job.assetId();
        if (assetId == null || assetId.isBlank()) {
          Object existingAsset = checkpoint.get("assetId");
          if (existingAsset != null && !existingAsset.toString().isBlank()) {
            assetId = existingAsset.toString();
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
                  composeSummary != null ? "gemini-omni+ffmpeg" : "gemini-omni",
                  "video",
                  uploaded.path());
          assetId = asset.id();
          jobs.attachAssetId(job.id(), assetId);
        } else {
          try {
            creatives.attachVideoUrl(job.orgId(), assetId, publicUrl, durationSec);
            creatives.attachMediaStoragePath(job.orgId(), assetId, uploaded.path());
          } catch (Exception e) {
            log.debug("Asset refresh for {} skipped: {}", assetId, e.getMessage());
          }
        }
        checkpoint.put("assetId", assetId);

        double estimatedCost =
            checkpoint.get("estimatedCostUsd") instanceof Number n
                ? n.doubleValue()
                : durationSec * 0.07;
        checkpoint.put("estimatedCostUsd", estimatedCost);
        checkpoint.put("costSource", "estimate");
        checkpoint.remove("composeLeaseOwner");
        checkpoint.remove("composeLeaseUntil");
        Map<String, Object> completed =
            VideoJobCheckpoint.withPhase(checkpoint, VideoPipelinePhase.COMPLETED, Instant.now());
        completed.put("phase", VideoPipelinePhase.COMPLETED.wire());

        if (!jobs.markCompleted(job.id(), mapper.writeValueAsString(completed))) {
          log.info("AI job {} already completed during compose (idempotent skip)", job.id());
          return;
        }
        usage.recordExtended(
            job.orgId(),
            job.userId(),
            job.jobType(),
            job.provider() == null ? "gemini" : job.provider(),
            job.model(),
            0,
            0,
            0,
            1,
            campaignId,
            true,
            "video compose",
            estimatedCost,
            null,
            "estimate",
            "usage-" + job.id());
      } finally {
        deleteDirQuiet(workDir);
      }
    } catch (Exception e) {
      if (!accepting.get() || (cancelFlags.get(jobId) != null && cancelFlags.get(jobId).get()
          && e.getMessage() != null
          && e.getMessage().toLowerCase().contains("cancel"))) {
        log.info("Compose left job {} durable for recovery after shutdown", jobId);
        return;
      }
      failJob(job, checkpoint, e);
    }
  }

  private void loadBaseFile(
      AiJob job,
      JsonNode input,
      JsonNode prior,
      Map<String, Object> checkpoint,
      Object checkpointLock,
      boolean videoComposeJob,
      java.nio.file.Path dest)
      throws Exception {
    String rawPath = VideoJobCheckpoint.rawStoragePath(prior);
    if (!rawPath.isBlank()) {
      try {
        storage.downloadToFileForOrg(job.orgId(), rawPath, dest);
        return;
      } catch (Exception e) {
        throw StudioJobException.storage("Failed to download raw video checkpoint: " + e.getMessage());
      }
    }
    if (videoComposeJob) {
      String baseUrl = input.path("baseVideoUrl").asText("");
      if (baseUrl.isBlank()) {
        throw StudioJobException.provider("baseVideoUrl is required for video_compose");
      }
      // Stream URL → temp file → durable raw checkpoint (no readAllBytes).
      try (var in = java.net.URI.create(baseUrl).toURL().openStream()) {
        java.nio.file.Files.copy(in, dest, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
      } catch (Exception e) {
        throw StudioJobException.storage("Failed to download base video URL: " + e.getMessage());
      }
      var uploaded =
          storage.uploadFixedFromFile(
              job.orgId(),
              VideoJobCheckpoint.RAW_FOLDER,
              VideoJobCheckpoint.rawObjectName(job.id()),
              "video/mp4",
              dest);
      if (!uploaded.ok()) {
        throw StudioJobException.storage("Failed to checkpoint base video: " + uploaded.error());
      }
      synchronized (checkpointLock) {
        checkpoint.put("rawStoragePath", uploaded.path());
        writeLease(job.id(), checkpoint, VideoPipelinePhase.COMPOSING, 84);
      }
      return;
    }
    throw StudioJobException.infra(
        "Missing rawStoragePath checkpoint — cannot compose without re-running Gemini");
  }

  private static void deleteDirQuiet(java.nio.file.Path dir) {
    if (dir == null) {
      return;
    }
    try (var walk = java.nio.file.Files.walk(dir)) {
      walk.sorted((a, b) -> b.compareTo(a))
          .forEach(
              p -> {
                try {
                  java.nio.file.Files.deleteIfExists(p);
                } catch (Exception ignored) {
                }
              });
    } catch (Exception ignored) {
    }
  }

  private void completeFromExisting(AiJob job, Map<String, Object> checkpoint, JsonNode prior)
      throws Exception {
    checkpoint.put("url", prior.path("url").asText(""));
    checkpoint.put(
        "storagePath",
        VideoJobCheckpoint.finalStoragePath(prior).isBlank()
            ? prior.path("storagePath").asText("")
            : VideoJobCheckpoint.finalStoragePath(prior));
    checkpoint.put("assetId", job.assetId());
    checkpoint.remove("composeLeaseOwner");
    checkpoint.remove("composeLeaseUntil");
    Map<String, Object> completed =
        VideoJobCheckpoint.withPhase(checkpoint, VideoPipelinePhase.COMPLETED, Instant.now());
    jobs.markCompleted(job.id(), mapper.writeValueAsString(completed));
  }

  private void failJob(AiJob job, Map<String, Object> checkpoint, Exception e) {
    StudioJobErrorKind kind = StudioJobErrorKind.classify(e);
    if (e instanceof DataAccessException) {
      kind = StudioJobErrorKind.DATABASE;
    }
    String safe = ErrorSanitizer.sanitize(e.getMessage() == null ? "Compose failed" : e.getMessage());
    String prefixed = "[" + kind.wire() + "] " + safe;
    Map<String, Object> failed = VideoJobCheckpoint.withError(checkpoint, kind, prefixed);
    failed.remove("composeLeaseOwner");
    failed.remove("composeLeaseUntil");
    boolean hasRaw = checkpoint.get("rawStoragePath") != null;
    // Never re-queue to Gemini when raw bytes already exist — stay durable for compose reclaim
    // or fail terminal. Re-queue only when there is nothing to resume.
    boolean retryableCompose =
        hasRaw
            && job.attempts() < job.maxAttempts()
            && (kind == StudioJobErrorKind.FFMPEG
                || kind == StudioJobErrorKind.STORAGE
                || kind == StudioJobErrorKind.INFRA
                || kind == StudioJobErrorKind.DATABASE);
    try {
      if (retryableCompose) {
        // Keep status=processing + raw checkpoint; clear lease for reclaim (no Gemini).
        failed.put("phase", VideoPipelinePhase.COMPOSING.wire());
        failed.put("lastComposeError", prefixed);
        String json = mapper.writeValueAsString(failed);
        jobs.markProgressResult(job.id(), VideoPipelinePhase.COMPOSING.defaultProgress(), json);
      } else {
        String json = mapper.writeValueAsString(failed);
        jobs.markFailedCompose(job.id(), prefixed, json, true);
      }
    } catch (Exception writeErr) {
      jobs.markFailed(job.id(), prefixed);
    }
    log.warn("Compose failed for {} kind={}: {}", job.id(), kind.wire(), safe);
  }

  /**
   * Atomically claim the compose lease via compare-and-swap on {@code result_json}. Prevents two
   * workers from both entering FFmpeg for the same job.
   */
  boolean tryAcquireLease(
      AiJob job, Map<String, Object> checkpoint, VideoPipelinePhase phase, int progress)
      throws Exception {
    for (int attempt = 0; attempt < 5; attempt++) {
      AiJob current = attempt == 0 ? job : jobs.findAny(job.id()).orElse(null);
      if (current == null || !"processing".equals(current.status())) {
        return false;
      }
      String expected =
          current.resultJson() == null || current.resultJson().isBlank()
              ? "{}"
              : current.resultJson();
      JsonNode prior = mapper.readTree(expected);
      if (!leaseAvailable(prior, workerId)) {
        return false;
      }
      checkpoint.clear();
      checkpoint.putAll(VideoJobCheckpoint.baseFrom(prior));
      checkpoint.put("composeLeaseOwner", workerId);
      checkpoint.put("composeLeaseUntil", Instant.now().plus(LEASE_TTL).toString());
      Map<String, Object> next = VideoJobCheckpoint.withPhase(checkpoint, phase, Instant.now());
      String nextJson = mapper.writeValueAsString(next);
      if (jobs.compareAndSetResultJson(current.id(), expected, progress, nextJson)) {
        return true;
      }
      Thread.sleep(25L * (attempt + 1));
    }
    return false;
  }

  private void writeLease(
      String jobId, Map<String, Object> checkpoint, VideoPipelinePhase phase, int progress)
      throws Exception {
    checkpoint.put("composeLeaseOwner", workerId);
    checkpoint.put("composeLeaseUntil", Instant.now().plus(LEASE_TTL).toString());
    Map<String, Object> next = VideoJobCheckpoint.withPhase(checkpoint, phase, Instant.now());
    jobs.markProgressResult(jobId, progress, mapper.writeValueAsString(next));
  }

  private boolean leaseAvailable(AiJob job) {
    try {
      JsonNode n =
          mapper.readTree(job.resultJson() == null || job.resultJson().isBlank() ? "{}" : job.resultJson());
      return leaseAvailable(n, workerId);
    } catch (Exception e) {
      return true;
    }
  }

  static boolean leaseAvailable(JsonNode result, String owner) {
    if (result == null || result.isNull()) {
      return true;
    }
    String leaseOwner = result.path("composeLeaseOwner").asText("");
    String untilRaw = result.path("composeLeaseUntil").asText("");
    if (leaseOwner.isBlank()) {
      return true;
    }
    if (leaseOwner.equals(owner)) {
      return true;
    }
    if (untilRaw.isBlank()) {
      return true;
    }
    try {
      Instant until = Instant.parse(untilRaw);
      return Instant.now().isAfter(until);
    } catch (Exception e) {
      return true;
    }
  }

  private static String textOrNull(JsonNode input, String field) {
    String v = input.path(field).asText("");
    return v == null || v.isBlank() ? null : v.trim();
  }

  @PreDestroy
  public void shutdown() {
    accepting.set(false);
    for (AtomicBoolean flag : cancelFlags.values()) {
      flag.set(true);
    }
    composer.cancelActive();
    executor.shutdown();
    try {
      if (!executor.awaitTermination(25, TimeUnit.SECONDS)) {
        executor.shutdownNow();
      }
    } catch (InterruptedException e) {
      executor.shutdownNow();
      Thread.currentThread().interrupt();
    }
    log.info("VideoComposeWorker shut down (in-flight jobs left durable for recovery)");
  }

  /** Test hook: whether the worker still accepts new work. */
  boolean isAccepting() {
    return accepting.get();
  }

  String workerId() {
    return workerId;
  }
}
