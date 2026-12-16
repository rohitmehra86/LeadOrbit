package com.leadorbit.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.media.FfmpegVideoComposer;
import com.leadorbit.media.SupabaseStorageService;
import com.leadorbit.store.AiCreatorStore;
import com.leadorbit.store.AiJobStore;
import com.leadorbit.store.AiJobStore.AiJob;
import com.leadorbit.store.AiUsageStore;
import com.leadorbit.store.CreativeAssetStore;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AiJobProcessorVideoRecoveryTest {

  @Mock AiJobStore jobs;
  @Mock ProviderAiGateway gateway;
  @Mock GeminiVideoClient geminiVideo;
  @Mock HeyGenClient heygen;
  @Mock FfmpegVideoComposer composer;
  @Mock SupabaseStorageService storage;
  @Mock CreativeAssetStore creatives;
  @Mock AiCreatorStore creators;
  @Mock AiUsageStore usage;
  @Mock VideoComposeWorker composeWorker;
  @Mock VideoRawCompletionService rawCompletion;

  ObjectMapper mapper = new ObjectMapper();
  AiJobProcessor processor;

  @BeforeEach
  void setUp() {
    processor =
        new AiJobProcessor(
            jobs,
            gateway,
            geminiVideo,
            heygen,
            composer,
            storage,
            creatives,
            creators,
            usage,
            composeWorker,
            rawCompletion,
            mapper,
            true,
            12);
    org.mockito.Mockito.lenient().doNothing().when(jobs).markProgress(anyString(), anyInt());
    org.mockito.Mockito.lenient().doNothing().when(jobs).markProgressResult(anyString(), anyInt(), anyString());
    org.mockito.Mockito.lenient().when(composeWorker.enqueue(anyString())).thenReturn(true);
  }

  @Test
  void recoveryWithRawCheckpointSkipsGeminiAndEnqueuesCompose() throws Exception {
    String result =
        """
        {"phase":"composing","rawStoragePath":"org1/ai-videos-raw/gemini-raw-job-r.mp4",\
        "durationSec":8,"interactionId":"ix-1"}
        """;
    AiJob job =
        new AiJob(
            "job-r",
            "org1",
            "user1",
            "video_generate",
            "processing",
            "gemini",
            "gemini-omni-1.2-flash",
            null,
            "{\"prompt\":\"tour\",\"videoType\":\"short_ad\",\"compose\":true}",
            result,
            null,
            88,
            2,
            3,
            null,
            Instant.now(),
            Instant.now(),
            null);

    invokeProcessVideo(job);

    verify(geminiVideo, never()).generateVideo(anyString(), anyInt(), anyString(), any(), any());
    verify(geminiVideo, never()).configured();
    verify(composeWorker).enqueue("job-r");
    ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
    verify(jobs).markProgressResult(eq("job-r"), eq(85), json.capture());
    assertThat(json.getValue()).contains("rawStoragePath");
    assertThat(json.getValue()).contains("\"phase\":\"composing\"");
  }

  @Test
  void freshGenerateCheckpointsRawThenEnqueuesWithoutInlineFfmpeg() throws Exception {
    AiJob job =
        new AiJob(
            "job-n",
            "org1",
            "user1",
            "video_generate",
            "processing",
            "gemini",
            "gemini-omni-1.2-flash",
            null,
            "{\"prompt\":\"tour\",\"videoType\":\"short_ad\",\"compose\":true,\"durationSec\":8}",
            "{}",
            null,
            10,
            1,
            3,
            null,
            Instant.now(),
            Instant.now(),
            null);
    when(geminiVideo.configured()).thenReturn(true);
    when(storage.configured()).thenReturn(true);
    byte[] bytes = new byte[180];
    when(geminiVideo.generateVideo(anyString(), anyInt(), anyString(), any(), any()))
        .thenReturn(
            new GeminiVideoClient.GeminiVideo(
                bytes, "video/mp4", "gemini-omni-1.2-flash", "ix-9", 8));
    when(storage.uploadFixed(
            eq("org1"), eq("ai-videos-raw"), eq("gemini-raw-job-n.mp4"), eq("video/mp4"), eq(bytes)))
        .thenReturn(
            new SupabaseStorageService.UploadResult(
                true, "org1/ai-videos-raw/gemini-raw-job-n.mp4", null, null, null));

    invokeProcessVideo(job);

    verify(composer, never()).compose(any());
    verify(composer, never()).compose(any(), any());
    verify(storage, never()).upload(anyString(), anyString(), anyString(), anyString(), any());
    verify(composeWorker).enqueue("job-n");
    ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
    verify(jobs).markProgressResult(eq("job-n"), eq(85), json.capture());
    assertThat(json.getValue()).contains("org1/ai-videos-raw/gemini-raw-job-n.mp4");
    assertThat(json.getValue()).contains("\"phase\":\"composing\"");
    assertThat(json.getValue()).contains("ix-9");
  }

  @Test
  void composeDisabledCompletesRawWithoutEnqueue() throws Exception {
    processor =
        new AiJobProcessor(
            jobs,
            gateway,
            geminiVideo,
            heygen,
            composer,
            storage,
            creatives,
            creators,
            usage,
            composeWorker,
            rawCompletion,
            mapper,
            false,
            12);
    String result =
        """
        {"phase":"composing","rawStoragePath":"org1/ai-videos-raw/gemini-raw-job-free.mp4",\
        "durationSec":8,"interactionId":"ix-free"}
        """;
    AiJob job =
        new AiJob(
            "job-free",
            "org1",
            "user1",
            "video_generate",
            "processing",
            "gemini",
            "gemini-omni-1.2-flash",
            null,
            "{\"prompt\":\"tour\",\"videoType\":\"short_ad\",\"compose\":true}",
            result,
            null,
            88,
            2,
            3,
            null,
            Instant.now(),
            Instant.now(),
            null);

    invokeProcessVideo(job);

    verify(geminiVideo, never()).generateVideo(anyString(), anyInt(), anyString(), any(), any());
    verify(composeWorker, never()).enqueue(anyString());
    verify(rawCompletion).completeFromCheckpoint(any(), any(), any());
  }

  @Test
  void phaseComposingWithoutRawDoesNotSkipGemini() throws Exception {
    AiJob job =
        new AiJob(
            "job-phase-only",
            "org1",
            "user1",
            "video_generate",
            "processing",
            "gemini",
            "gemini-omni-1.2-flash",
            null,
            "{\"prompt\":\"tour\",\"videoType\":\"short_ad\",\"compose\":true,\"durationSec\":8}",
            "{\"phase\":\"composing\"}",
            null,
            85,
            1,
            3,
            null,
            Instant.now(),
            Instant.now(),
            null);
    when(geminiVideo.configured()).thenReturn(true);
    when(storage.configured()).thenReturn(true);
    byte[] bytes = new byte[120];
    when(geminiVideo.generateVideo(anyString(), anyInt(), anyString(), any(), any()))
        .thenReturn(
            new GeminiVideoClient.GeminiVideo(
                bytes, "video/mp4", "gemini-omni-1.2-flash", "ix-phase", 8));
    when(storage.uploadFixed(anyString(), anyString(), anyString(), anyString(), any()))
        .thenReturn(
            new SupabaseStorageService.UploadResult(
                true, "org1/ai-videos-raw/gemini-raw-job-phase-only.mp4", null, null, null));

    invokeProcessVideo(job);

    verify(geminiVideo).generateVideo(anyString(), anyInt(), anyString(), any(), any());
    verify(composeWorker).enqueue("job-phase-only");
  }

  private void invokeProcessVideo(AiJob job) throws Exception {
    var m = AiJobProcessor.class.getDeclaredMethod("processVideo", AiJob.class);
    m.setAccessible(true);
    m.invoke(processor, job);
  }
}
