package com.leadorbit.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.media.FfmpegVideoComposer;
import com.leadorbit.media.SupabaseStorageService;
import com.leadorbit.store.AiJobStore;
import com.leadorbit.store.AiJobStore.AiJob;
import com.leadorbit.store.AiUsageStore;
import com.leadorbit.store.CreativeAssetStore;
import com.leadorbit.store.CreativeAssetStore.Asset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class VideoComposeWorkerTest {

  @Mock AiJobStore jobs;
  @Mock FfmpegVideoComposer composer;
  @Mock SupabaseStorageService storage;
  @Mock CreativeAssetStore creatives;
  @Mock AiUsageStore usage;
  @Mock VideoRawCompletionService rawCompletion;

  ObjectMapper mapper = new ObjectMapper();
  VideoComposeWorker worker;
  AtomicReference<String> lastResultJson = new AtomicReference<>("{}");

  @BeforeEach
  void setUp() throws Exception {
    worker =
        new VideoComposeWorker(
            jobs, composer, storage, creatives, usage, rawCompletion, mapper, 1, 50, true);
    lastResultJson.set("{}");
    org.mockito.Mockito.lenient()
        .doAnswer(
            inv -> {
              lastResultJson.set(inv.getArgument(2));
              return null;
            })
        .when(jobs)
        .markProgressResult(anyString(), anyInt(), anyString());
    org.mockito.Mockito.lenient()
        .when(jobs.compareAndSetResultJson(anyString(), anyString(), anyInt(), anyString()))
        .thenAnswer(
            inv -> {
              lastResultJson.set(inv.getArgument(3));
              return true;
            });
    org.mockito.Mockito.lenient().when(jobs.markCompleted(anyString(), anyString())).thenReturn(true);
    org.mockito.Mockito.lenient().doNothing().when(jobs).attachAssetId(anyString(), anyString());
    org.mockito.Mockito.lenient()
        .when(
            usage.recordExtended(
                anyString(),
                anyString(),
                anyString(),
                anyString(),
                anyString(),
                anyInt(),
                anyInt(),
                anyInt(),
                anyInt(),
                any(),
                eq(true),
                anyString(),
                any(),
                isNull(),
                anyString(),
                anyString()))
        .thenReturn(true);
    org.mockito.Mockito.lenient()
        .doAnswer(
            inv -> {
              Path dest = inv.getArgument(2);
              try {
                Files.write(dest, new byte[200]);
              } catch (java.io.IOException e) {
                throw new RuntimeException(e);
              }
              return null;
            })
        .when(storage)
        .downloadToFileForOrg(anyString(), anyString(), any());
  }

  @Test
  void runJobComposesUploadsAndCompletes() throws Exception {
    byte[] composed = new byte[220];
    when(jobs.findAny("job-1")).thenReturn(Optional.of(processingJob("job-1", rawCheckpoint())));
    when(composer.available()).thenReturn(true);
    when(composer.composeToFile(any(), any()))
        .thenAnswer(
            inv -> {
              Path work = Files.createTempDirectory("lo-test-compose-");
              Path out = work.resolve("out.mp4");
              Files.write(out, composed);
              return new FfmpegVideoComposer.ComposeFileResult(out, work, "video/mp4", "base+cta");
            });
    when(storage.configured()).thenReturn(true);
    when(storage.uploadFixedFromFile(
            eq("org1"), eq("ai-videos"), eq("gemini-job-1.mp4"), eq("video/mp4"), any()))
        .thenReturn(
            new SupabaseStorageService.UploadResult(
                true,
                "org1/ai-videos/gemini-job-1.mp4",
                "https://signed.example/v.mp4",
                "https://signed.example/v.mp4",
                null));
    when(creatives.createVideo(
            eq("org1"),
            eq("user1"),
            isNull(),
            isNull(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            eq("https://signed.example/v.mp4"),
            anyInt(),
            anyString(),
            eq("video"),
            eq("org1/ai-videos/gemini-job-1.mp4")))
        .thenReturn(sampleAsset());

    worker.runJob("job-1");

    verify(composer).composeToFile(any(), any());
    verify(storage).uploadFixedFromFile(anyString(), anyString(), anyString(), anyString(), any());
    verify(jobs).markCompleted(eq("job-1"), anyString());
    verify(jobs).attachAssetId("job-1", "asset-1");
    ArgumentCaptor<String> result = ArgumentCaptor.forClass(String.class);
    verify(jobs).markCompleted(eq("job-1"), result.capture());
    assertThat(result.getValue()).contains("\"phase\":\"completed\"");
    assertThat(result.getValue()).contains("org1/ai-videos/gemini-job-1.mp4");
  }

  @Test
  void composeDisabledCompletesRawWithoutFfmpeg() throws Exception {
    worker =
        new VideoComposeWorker(
            jobs, composer, storage, creatives, usage, rawCompletion, mapper, 1, 50, false);
    when(jobs.findAny("job-raw")).thenReturn(Optional.of(processingJob("job-raw", rawCheckpoint())));

    worker.runJob("job-raw");

    verify(rawCompletion).completeFromCheckpoint(any(), any(), any());
    verify(composer, never()).composeToFile(any(), any());
    verify(composer, never()).compose(any(), any());
  }

  @Test
  void duplicateExecutionSkipsSecondAssetWhenAlreadyComplete() throws Exception {
    String done =
        """
        {"phase":"uploading","rawStoragePath":"org1/ai-videos-raw/gemini-raw-job-dup.mp4",\
        "storagePath":"org1/ai-videos/gemini-job-dup.mp4","url":"https://signed.example/v.mp4",\
        "assetId":"asset-1","durationSec":8}
        """;
    AiJob job =
        new AiJob(
            "job-dup",
            "org1",
            "user1",
            "video_generate",
            "processing",
            "gemini",
            "gemini-omni-1.2-flash",
            null,
            "{\"videoType\":\"short_ad\",\"compose\":true,\"headline\":\"H\"}",
            done,
            null,
            93,
            1,
            3,
            "asset-1",
            Instant.now(),
            Instant.now(),
            null);
    when(jobs.findAny("job-dup")).thenReturn(Optional.of(job));

    worker.runJob("job-dup");

    verify(composer, never()).composeToFile(any(), any());
    verify(storage, never()).downloadToFileForOrg(anyString(), anyString(), any());
    verify(creatives, never())
        .createVideo(
            anyString(),
            anyString(),
            any(),
            any(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            any(),
            anyString(),
            anyString(),
            anyString());
    verify(jobs).markCompleted(eq("job-dup"), anyString());
  }

  @Test
  void ffmpegFailureClassifiedAndKeepsRawCheckpoint() throws Exception {
    when(jobs.findAny("job-ff")).thenReturn(Optional.of(processingJob("job-ff", rawCheckpoint())));
    when(composer.available()).thenReturn(true);
    when(composer.composeToFile(any(), any())).thenThrow(new IllegalStateException("ffmpeg timed out"));

    worker.runJob("job-ff");

    verify(jobs, never()).markCompleted(anyString(), anyString());
    ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
    verify(jobs, atLeastOnce()).markProgressResult(eq("job-ff"), anyInt(), json.capture());
    String last = json.getAllValues().get(json.getAllValues().size() - 1);
    assertThat(last).contains("rawStoragePath");
    assertThat(last).contains("\"phase\":\"composing\"");
    assertThat(last).contains("ffmpeg");
  }

  @Test
  void uploadFailureClassifiedAsStorage() throws Exception {
    when(jobs.findAny("job-up")).thenReturn(Optional.of(processingJob("job-up", rawCheckpoint())));
    when(composer.available()).thenReturn(true);
    when(composer.composeToFile(any(), any()))
        .thenAnswer(
            inv -> {
              Path work = Files.createTempDirectory("lo-test-up-");
              Path out = work.resolve("out.mp4");
              Files.write(out, new byte[210]);
              return new FfmpegVideoComposer.ComposeFileResult(out, work, "video/mp4", "base");
            });
    when(storage.configured()).thenReturn(true);
    when(storage.uploadFixedFromFile(anyString(), anyString(), anyString(), anyString(), any()))
        .thenReturn(new SupabaseStorageService.UploadResult(false, null, null, null, "boom"));

    worker.runJob("job-up");

    verify(jobs, never()).markCompleted(anyString(), anyString());
    ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
    verify(jobs, atLeastOnce()).markProgressResult(eq("job-up"), anyInt(), json.capture());
    assertThat(json.getAllValues().get(json.getAllValues().size() - 1)).contains("storage");
  }

  @Test
  void gracefulShutdownStopsAcceptingWithoutFailingJob() throws Exception {
    when(jobs.findAny("job-sd")).thenReturn(Optional.of(processingJob("job-sd", rawCheckpoint())));
    when(composer.available()).thenReturn(true);
    when(composer.composeToFile(any(), any()))
        .thenAnswer(
            inv -> {
              AtomicBoolean flag = inv.getArgument(1);
              worker.shutdown();
              flag.set(true);
              throw new IllegalStateException("ffmpeg cancelled");
            });

    worker.runJob("job-sd");

    assertThat(worker.isAccepting()).isFalse();
    verify(jobs, never()).markCompleted(anyString(), anyString());
    verify(jobs, never()).markFailedCompose(anyString(), anyString(), anyString(), eq(true));
    verify(jobs, never()).markFailed(anyString(), anyString());
  }

  @Test
  void leaseBlocksOtherOwnerUntilExpired() {
    String until = Instant.now().plusSeconds(120).toString();
    var node =
        mapper
            .createObjectNode()
            .put("composeLeaseOwner", "other")
            .put("composeLeaseUntil", until);
    assertThat(VideoComposeWorker.leaseAvailable(node, "me")).isFalse();
    var expired =
        mapper
            .createObjectNode()
            .put("composeLeaseOwner", "other")
            .put("composeLeaseUntil", Instant.now().minusSeconds(5).toString());
    assertThat(VideoComposeWorker.leaseAvailable(expired, "me")).isTrue();
  }

  @Test
  void enqueueRejectedAfterShutdown() {
    worker.shutdown();
    assertThat(worker.enqueue("job-x")).isFalse();
  }

  @Test
  void leaseCasFailureSkipsDuplicateCompose() throws Exception {
    when(jobs.findAny("job-race")).thenReturn(Optional.of(processingJob("job-race", rawCheckpoint())));
    when(jobs.compareAndSetResultJson(anyString(), anyString(), anyInt(), anyString()))
        .thenReturn(false);

    worker.runJob("job-race");

    verify(composer, never()).composeToFile(any(), any());
    verify(storage, never()).downloadToFileForOrg(anyString(), anyString(), any());
    verify(jobs, never()).markCompleted(anyString(), anyString());
  }

  private AiJob processingJob(String id, String resultJson) {
    return new AiJob(
        id,
        "org1",
        "user1",
        "video_generate",
        "processing",
        "gemini",
        "gemini-omni-1.2-flash",
        null,
        "{\"videoType\":\"short_ad\",\"compose\":true,\"headline\":\"Tour\",\"ctaText\":\"Book\",\"aspectRatio\":\"9:16\"}",
        resultJson,
        null,
        85,
        1,
        3,
        null,
        Instant.now(),
        Instant.now(),
        null);
  }

  private String rawCheckpoint() {
    return """
        {"phase":"composing","rawStoragePath":"org1/ai-videos-raw/gemini-raw-job-1.mp4",\
        "durationSec":8,"model":"gemini-omni-1.2-flash","provider":"gemini"}
        """;
  }

  private Asset sampleAsset() {
    return new Asset(
        "asset-1",
        "org1",
        null,
        null,
        "Tour",
        "instagram_reels",
        "",
        "Tour",
        "",
        "LEARN_MORE",
        null,
        "org1/ai-videos/gemini-job-1.mp4",
        "video",
        "https://signed.example/v.mp4",
        8,
        "gemini-omni+ffmpeg",
        "draft",
        null,
        "user1",
        Instant.now());
  }
}
