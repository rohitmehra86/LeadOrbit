package com.leadorbit.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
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
import com.leadorbit.store.CreativeAssetStore.Asset;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Image jobs must upload bytes, create a library asset when none is linked, and return a
 * retrievable assetId — matching the video job persistence path.
 */
@ExtendWith(MockitoExtension.class)
class AiJobProcessorImagePersistTest {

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
    org.mockito.Mockito.lenient().doNothing().when(jobs).markProgress(anyString(), anyInt());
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
  }

  @Test
  void generateWithoutAssetIdUploadsCreatesAssetAndLinksJob() throws Exception {
    byte[] png = new byte[] {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a};
    when(gateway.generateImage(eq("org1"), eq("user1"), eq("openai"), isNull(), anyString(), eq("1024x1024")))
        .thenReturn(
            new ProviderAiGateway.ImageOutcome(
                null, null, "gpt-image-2.5-sunburst", "openai", png, "image/png"));
    when(storage.configured()).thenReturn(true);
    when(storage.upload(eq("org1"), eq("ai-images"), anyString(), eq("image/png"), eq(png)))
        .thenReturn(
            new SupabaseStorageService.UploadResult(
                true,
                "org1/ai-images/gen-job-img.png",
                "https://signed.example/img.png",
                "https://signed.example/img.png",
                null));
    Asset created =
        sampleAsset(
            "asset-new",
            "https://signed.example/img.png",
            "org1/ai-images/gen-job-img.png");
    when(creatives.create(
            eq("org1"),
            eq("user1"),
            isNull(),
            isNull(),
            anyString(),
            eq("facebook_feed"),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            eq("https://signed.example/img.png"),
            eq("org1/ai-images/gen-job-img.png"),
            eq("studio-ai")))
        .thenReturn(created);

    invokeProcessImage(job("job-img", null, "image_generate"));

    verify(storage).upload(eq("org1"), eq("ai-images"), anyString(), eq("image/png"), eq(png));
    verify(creatives)
        .create(
            eq("org1"),
            eq("user1"),
            isNull(),
            isNull(),
            anyString(),
            eq("facebook_feed"),
            anyString(),
            anyString(),
            anyString(),
            anyString(),
            eq("https://signed.example/img.png"),
            eq("org1/ai-images/gen-job-img.png"),
            eq("studio-ai"));
    verify(jobs).attachAssetId("job-img", "asset-new");
    ArgumentCaptor<String> resultCap = ArgumentCaptor.forClass(String.class);
    verify(jobs).markCompleted(eq("job-img"), resultCap.capture());
    assertThat(resultCap.getValue()).contains("asset-new");
    assertThat(resultCap.getValue()).contains("org1/ai-images/gen-job-img.png");
    assertThat(resultCap.getValue()).contains("https://signed.example/img.png");
  }

  @Test
  void generateWithExistingAssetIdUpdatesFieldsWithoutCreate() throws Exception {
    byte[] png = new byte[] {1, 2, 3};
    when(gateway.generateImage(eq("org1"), eq("user1"), eq("openai"), isNull(), anyString(), eq("1024x1024")))
        .thenReturn(
            new ProviderAiGateway.ImageOutcome(
                null, null, "gpt-image-2.5-sunburst", "openai", png, "image/png"));
    when(storage.configured()).thenReturn(true);
    when(storage.upload(eq("org1"), eq("ai-images"), anyString(), eq("image/png"), eq(png)))
        .thenReturn(
            new SupabaseStorageService.UploadResult(
                true,
                "org1/ai-images/gen-existing.png",
                "https://signed.example/existing.png",
                "https://signed.example/existing.png",
                null));
    Asset existing =
        sampleAsset("asset-existing", "https://old.example/x.png", "org1/ai-images/old.png");
    when(creatives.find("org1", "asset-existing")).thenReturn(Optional.of(existing));
    when(creatives.updateFields(
            eq("org1"),
            eq("asset-existing"),
            eq("user1"),
            any(),
            any(),
            any(),
            any(),
            eq("https://signed.example/existing.png"),
            eq("org1/ai-images/gen-existing.png"),
            any()))
        .thenReturn(existing);
    when(creatives.attachMediaStoragePath("org1", "asset-existing", "org1/ai-images/gen-existing.png"))
        .thenReturn(existing);

    invokeProcessImage(job("job-upd", "asset-existing", "image_generate"));

    verify(creatives, never())
        .create(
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
            anyString(),
            anyString());
    verify(creatives)
        .updateFields(
            eq("org1"),
            eq("asset-existing"),
            eq("user1"),
            any(),
            any(),
            any(),
            any(),
            eq("https://signed.example/existing.png"),
            eq("org1/ai-images/gen-existing.png"),
            any());
    ArgumentCaptor<String> resultCap = ArgumentCaptor.forClass(String.class);
    verify(jobs).markCompleted(eq("job-upd"), resultCap.capture());
    assertThat(resultCap.getValue()).contains("asset-existing");
  }

  @Test
  void failsWhenStorageNotConfiguredAndOnlyBytesReturned() throws Exception {
    byte[] png = new byte[] {9};
    when(gateway.generateImage(eq("org1"), eq("user1"), eq("openai"), isNull(), anyString(), eq("1024x1024")))
        .thenReturn(
            new ProviderAiGateway.ImageOutcome(
                null, null, "gpt-image-2.5-sunburst", "openai", png, "image/png"));
    when(storage.configured()).thenReturn(false);

    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> invokeProcessImage(job("job-nostore", null, "image_generate")))
        .hasCauseInstanceOf(IllegalStateException.class)
        .cause()
        .hasMessageContaining("Supabase Storage is not configured");
    verify(creatives, never())
        .create(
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
            anyString(),
            anyString());
    verify(jobs, never()).markCompleted(anyString(), anyString());
  }

  private void invokeProcessImage(AiJob job) throws Exception {
    var m = AiJobProcessor.class.getDeclaredMethod("processImage", AiJob.class);
    m.setAccessible(true);
    m.invoke(processor, job);
  }

  private static AiJob job(String id, String assetId, String type) {
    return new AiJob(
        id,
        "org1",
        "user1",
        type,
        "processing",
        "openai",
        null,
        null,
        "{\"prompt\":\"Premium living room\",\"size\":\"1024x1024\"}",
        null,
        null,
        10,
        1,
        3,
        assetId,
        Instant.now(),
        Instant.now(),
        null);
  }

  private static Asset sampleAsset(String id, String url, String path) {
    return new Asset(
        id,
        "org1",
        null,
        null,
        "Studio image",
        "facebook_feed",
        "",
        "AI generated image",
        "",
        "LEARN_MORE",
        url,
        path,
        "image",
        null,
        null,
        "studio-ai",
        "draft",
        null,
        "user1",
        Instant.now());
  }
}
