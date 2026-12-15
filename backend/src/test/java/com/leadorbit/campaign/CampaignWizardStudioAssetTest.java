package com.leadorbit.campaign;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.billing.QuotaService;
import com.leadorbit.media.CreativeMediaService;
import com.leadorbit.media.StudioWizardBridge;
import com.leadorbit.meta.MetaLaunchService;
import com.leadorbit.meta.MetaTargetingAdapter;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.UserStore;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Ensures approved Studio assets flow into the existing MetaLaunchService creativeMediaId path —
 * not a duplicate Meta publisher.
 */
@ExtendWith(MockitoExtension.class)
class CampaignWizardStudioAssetTest {

  @Mock OrgAccessService access;
  @Mock QuotaService quotas;
  @Mock MetaLaunchService launch;
  @Mock MetaTargetingAdapter targetingAdapter;
  @Mock UserStore users;
  @Mock JdbcTemplate jdbc;
  @Mock StudioWizardBridge bridge;

  CampaignWizardService wizard;

  @BeforeEach
  void setUp() throws Exception {
    wizard =
        new CampaignWizardService(
            access, quotas, launch, targetingAdapter, users, jdbc, new ObjectMapper(), bridge);
    doNothing().when(quotas).assertCanLaunchCampaign(anyString());
    lenient().doReturn(Map.of()).when(targetingAdapter).adapt(anyString(), anyBoolean());
    lenient()
        .doAnswer(inv -> 1)
        .when(jdbc)
        .update(anyString(), any(), any(), any(), any(), any(), any());
  }

  @Test
  void importsStudioAssetWhenMediaIdMissingAndPassesCreativeMediaIdToPrepare() throws Exception {
    when(access.requireMembership("org1")).thenReturn("user1");
    when(bridge.importApprovedAsset("org1", "user1", "studio-asset-1"))
        .thenReturn(
            new CreativeMediaService.MediaAsset(
                "media-exported-1",
                "org1",
                null,
                "org1/creatives/image/x.png",
                "image/png",
                CreativeMediaService.KIND_IMAGE,
                12,
                "studio-image.png",
                "supabase"));
    when(launch.prepare(eq("org1"), anyMap()))
        .thenAnswer(
            inv -> {
              @SuppressWarnings("unchecked")
              Map<String, Object> draft = new LinkedHashMap<>(inv.getArgument(1));
              draft.put("status", "prepared");
              return draft;
            });

    Map<String, Object> brief = new LinkedHashMap<>();
    brief.put("project", "Green Valley");
    brief.put("ptype", "Flat");
    brief.put("city", "Rajpura");
    brief.put("goal", "Site visits");
    brief.put("budget", 1000);
    brief.put("audienceJson", "{}");

    Map<String, Object> creative = new LinkedHashMap<>();
    creative.put("mode", "upload");
    creative.put("studioAssetId", "studio-asset-1");

    Map<String, Object> result =
        wizard.launch("org1", brief, "A", false, false, creative);

    ArgumentCaptor<Map<String, Object>> draftCap = ArgumentCaptor.forClass(Map.class);
    verify(launch).prepare(eq("org1"), draftCap.capture());
    assertThat(draftCap.getValue().get("creativeMediaId")).isEqualTo("media-exported-1");
    assertThat(draftCap.getValue().get("creativeMediaType")).isEqualTo("image");
    assertThat(result.get("status")).isEqualTo("prepared");
    verify(bridge).importApprovedAsset("org1", "user1", "studio-asset-1");
  }

  @Test
  void prefersExistingMediaIdAndSkipsStudioImport() throws Exception {
    when(access.requireMembership("org1")).thenReturn("user1");
    when(launch.prepare(eq("org1"), anyMap()))
        .thenAnswer(
            inv -> {
              @SuppressWarnings("unchecked")
              Map<String, Object> draft = new LinkedHashMap<>(inv.getArgument(1));
              draft.put("status", "prepared");
              return draft;
            });

    Map<String, Object> brief = new LinkedHashMap<>();
    brief.put("project", "Green Valley");
    brief.put("ptype", "Flat");
    brief.put("city", "Rajpura");
    brief.put("goal", "Site visits");
    brief.put("budget", 1000);
    brief.put("audienceJson", "{}");

    Map<String, Object> creative = new LinkedHashMap<>();
    creative.put("mode", "upload");
    creative.put("mediaType", "image");
    creative.put("mediaId", "already-exported");
    creative.put("studioAssetId", "studio-asset-1");

    wizard.launch("org1", brief, "A", false, false, creative);

    verify(bridge, never()).importApprovedAsset(anyString(), anyString(), anyString());
    ArgumentCaptor<Map<String, Object>> draftCap = ArgumentCaptor.forClass(Map.class);
    verify(launch).prepare(eq("org1"), draftCap.capture());
    assertThat(draftCap.getValue().get("creativeMediaId")).isEqualTo("already-exported");
  }

  @Test
  void surfacesStudioImportConflicts() throws Exception {
    when(access.requireMembership("org1")).thenReturn("user1");
    when(bridge.importApprovedAsset("org1", "user1", "draft-asset"))
        .thenThrow(
            new ResponseStatusException(
                org.springframework.http.HttpStatus.CONFLICT,
                "Approve the creative in Studio before exporting to the Wizard"));

    Map<String, Object> brief = new LinkedHashMap<>();
    brief.put("project", "Green Valley");
    brief.put("ptype", "Flat");
    brief.put("city", "Rajpura");
    brief.put("goal", "Site visits");
    brief.put("budget", 1000);
    brief.put("audienceJson", "{}");

    Map<String, Object> creative = new LinkedHashMap<>();
    creative.put("mode", "upload");
    creative.put("studioAssetId", "draft-asset");

    assertThatThrownBy(() -> wizard.launch("org1", brief, "A", false, false, creative))
        .isInstanceOf(ResponseStatusException.class)
        .hasMessageContaining("Approve");
    verify(launch, never()).prepare(anyString(), anyMap());
  }
}
