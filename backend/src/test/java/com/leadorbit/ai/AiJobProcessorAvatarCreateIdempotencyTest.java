package com.leadorbit.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.media.FfmpegVideoComposer;
import com.leadorbit.media.SupabaseStorageService;
import com.leadorbit.store.AiCreatorStore;
import com.leadorbit.store.AiCreatorStore.Creator;
import com.leadorbit.store.AiJobStore;
import com.leadorbit.store.AiJobStore.AiJob;
import com.leadorbit.store.AiUsageStore;
import com.leadorbit.store.CreativeAssetStore;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Crash/retry must not call HeyGen {@code POST /v3/avatars} twice for the same job.
 */
@ExtendWith(MockitoExtension.class)
class AiJobProcessorAvatarCreateIdempotencyTest {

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

  ObjectMapper mapper = new ObjectMapper();
  AiJobProcessor processor;
  AtomicReference<String> partialJson = new AtomicReference<>();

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
            org.mockito.Mockito.mock(VideoRawCompletionService.class),
            mapper,
            true,
            12);
    partialJson.set(null);
    org.mockito.Mockito.lenient()
        .doAnswer(
            inv -> {
              partialJson.set(inv.getArgument(1));
              return null;
            })
        .when(jobs)
        .markPartialResult(anyString(), anyString());
    org.mockito.Mockito.lenient().when(jobs.markCompleted(anyString(), anyString())).thenReturn(true);
    org.mockito.Mockito.lenient().doNothing().when(jobs).markProgress(anyString(), anyInt());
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
                isNull(),
                eq(true),
                anyString(),
                any(),
                isNull(),
                anyString(),
                anyString()))
        .thenReturn(true);
  }

  @Test
  void firstRunCreatesAvatarAndCheckpointsId() throws Exception {
    Creator creator = sampleCreator(null, "pending_provider");
    when(creators.find("org1", "c1")).thenReturn(Optional.of(creator));
    when(heygen.createPhotoAvatar("Host", "https://example/ref.jpg"))
        .thenReturn(new HeyGenClient.AvatarCreateResult("av_new", "ready", "{}"));
    when(creators.markProvider(eq("org1"), eq("c1"), eq("av_new"), anyString(), isNull()))
        .thenReturn(creator);

    AiJob job = job("job-1", null);
    invokeAvatarCreate(job);

    verify(heygen, times(1)).createPhotoAvatar(anyString(), anyString());
    assertThat(partialJson.get()).contains("av_new");
    ArgumentCaptor<String> resultCap = ArgumentCaptor.forClass(String.class);
    verify(jobs).markCompleted(eq("job-1"), resultCap.capture());
    assertThat(resultCap.getValue()).contains("av_new");
  }

  @Test
  void retryWithCheckpointDoesNotCreateAgain() throws Exception {
    Creator creator = sampleCreator(null, "processing");
    when(creators.find("org1", "c1")).thenReturn(Optional.of(creator));
    when(heygen.getPhotoAvatar("av_ckpt"))
        .thenReturn(new HeyGenClient.AvatarCreateResult("av_ckpt", "ready", "{}"));
    when(creators.markProvider(eq("org1"), eq("c1"), eq("av_ckpt"), anyString(), isNull()))
        .thenReturn(creator);

    String checkpoint =
        "{\"creatorId\":\"c1\",\"providerAvatarId\":\"av_ckpt\",\"status\":\"processing\",\"phase\":\"polling\"}";
    AiJob job = job("job-2", checkpoint);
    invokeAvatarCreate(job);

    verify(heygen, never()).createPhotoAvatar(anyString(), anyString());
    verify(heygen, times(1)).getPhotoAvatar("av_ckpt");
    verify(jobs).markCompleted(eq("job-2"), anyString());
  }

  @Test
  void retryReusesCreatorProviderAvatarIdWithoutCreate() throws Exception {
    Creator creator = sampleCreator("av_on_creator", "processing");
    when(creators.find("org1", "c1")).thenReturn(Optional.of(creator));
    when(heygen.getPhotoAvatar("av_on_creator"))
        .thenReturn(new HeyGenClient.AvatarCreateResult("av_on_creator", "ready", "{}"));
    when(creators.markProvider(eq("org1"), eq("c1"), eq("av_on_creator"), anyString(), isNull()))
        .thenReturn(creator);

    AiJob job = job("job-3", null);
    invokeAvatarCreate(job);

    verify(heygen, never()).createPhotoAvatar(anyString(), anyString());
    verify(heygen).getPhotoAvatar("av_on_creator");
  }

  @Test
  void reconcilesProcessingCheckpointThenCompletesWithoutSecondCreate() throws Exception {
    Creator creator = sampleCreator("av_mid", "processing");
    when(creators.find("org1", "c1")).thenReturn(Optional.of(creator));
    when(heygen.getPhotoAvatar("av_mid"))
        .thenReturn(new HeyGenClient.AvatarCreateResult("av_mid", "processing", "{}"))
        .thenReturn(new HeyGenClient.AvatarCreateResult("av_mid", "ready", "{}"));
    when(creators.markProvider(eq("org1"), eq("c1"), eq("av_mid"), anyString(), isNull()))
        .thenReturn(creator);

    String checkpoint =
        "{\"providerAvatarId\":\"av_mid\",\"status\":\"processing\",\"phase\":\"polling\"}";
    // Avoid long sleeps: first GET returns processing then ready in the poll loop.
    // Stub Thread.sleep by using ready on second get inside the loop — first reconcile get
    // returns processing, then loop polls once to ready.
    invokeAvatarCreate(job("job-4", checkpoint));

    verify(heygen, never()).createPhotoAvatar(anyString(), anyString());
    verify(heygen, times(2)).getPhotoAvatar("av_mid");
  }

  private void invokeAvatarCreate(AiJob job) throws Exception {
    var m = AiJobProcessor.class.getDeclaredMethod("processAvatarCreate", AiJob.class);
    m.setAccessible(true);
    m.invoke(processor, job);
  }

  private static AiJob job(String id, String resultJson) {
    return new AiJob(
        id,
        "org1",
        "user1",
        "avatar_create",
        "processing",
        "heygen",
        "photo_avatar",
        "avatar-create-c1",
        "{\"creatorId\":\"c1\"}",
        resultJson,
        null,
        40,
        1,
        3,
        null,
        Instant.now(),
        Instant.now(),
        null);
  }

  private static Creator sampleCreator(String providerAvatarId, String status) {
    Instant now = Instant.now();
    return new Creator(
        "c1",
        "org1",
        "Host",
        null,
        "https://example/ref.jpg",
        "org1/creators/ref.jpg",
        null,
        "en",
        null,
        "heygen",
        providerAvatarId,
        status,
        true,
        "consent",
        now,
        "user1",
        null,
        null,
        null,
        null,
        "user1",
        now);
  }
}
