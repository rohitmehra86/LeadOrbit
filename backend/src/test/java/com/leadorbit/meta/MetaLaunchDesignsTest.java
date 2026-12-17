package com.leadorbit.meta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.config.AppProperties;
import com.leadorbit.media.CreativeMediaService;
import com.leadorbit.media.CreativeMediaService.MediaAsset;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.MetaConnectionStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Photo campaigns: one ad per design, and a 9:16 Stories image for website lead ads. */
class MetaLaunchDesignsTest {
  static final String ORG = "org1";

  MetaConnectionStore connections = mock(MetaConnectionStore.class);
  LeadStore leads = mock(LeadStore.class);
  MetaGraphClient graph = mock(MetaGraphClient.class);
  CreativeMediaService media = mock(CreativeMediaService.class);
  MetaLaunchService launch;

  /** Every creative body sent to Meta, in order. */
  List<Map<String, Object>> creatives = new ArrayList<>();
  List<Map<String, Object>> ads = new ArrayList<>();
  boolean refuseStories;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() throws Exception {
    launch =
        new MetaLaunchService(
            connections, leads, graph, mock(MetaOAuthService.class), mock(AppProperties.class), media, null);
    when(connections.toPublic(ORG)).thenReturn(mock(MetaConnectionStore.PublicConnection.class));
    when(connections.findSecrets(ORG))
        .thenReturn(
            Optional.of(
                new MetaConnectionStore.Connection(
                    ORG, "tok", "act_1", "page1", "px1", null, null, null, null, "ig1", "adi", null,
                    null, null, null, null, null)));
    for (String id : List.of("m1", "m2", "m3", "s1", "s2", "s3")) {
      when(media.require(ORG, id, CreativeMediaService.KIND_IMAGE))
          .thenReturn(new MediaAsset(id, ORG, null, "p/" + id, "image/jpeg", "image", 10, id + ".jpg", "local"));
    }
    when(media.readBytes(any())).thenReturn(new byte[] {1, 2, 3});
    when(graph.uploadAdImage(anyString(), anyString(), anyString(), anyString()))
        .thenAnswer(inv -> "hash_" + inv.getArgument(3));
    AtomicInteger n = new AtomicInteger();
    when(graph.createObject(anyString(), anyString(), any()))
        .thenAnswer(
            inv -> {
              String path = inv.getArgument(0);
              Map<String, Object> body = new LinkedHashMap<>((Map<String, Object>) inv.getArgument(2));
              if (path.endsWith("/campaigns")) return "camp1";
              if (path.endsWith("/adsets")) return "adset1";
              if (path.endsWith("/adcreatives")) {
                if (refuseStories && body.containsKey("asset_feed_spec")) {
                  throw new IllegalStateException("Meta: (#100) Invalid parameter");
                }
                creatives.add(body);
                return "cr" + n.incrementAndGet();
              }
              if (path.endsWith("/ads")) {
                ads.add(body);
                return "ad" + ads.size();
              }
              throw new IllegalStateException(path);
            });
  }

  Map<String, Object> plan(String destination) {
    Map<String, Object> p = new LinkedHashMap<>();
    p.put("name", "Dev State");
    p.put("localCampaignId", "local1");
    p.put("geo", "IN");
    p.put("budgetAmount", 500);
    p.put("landingPageUrl", "https://app.test/p/org1/dev-state");
    p.put("primaryText", "2 & 3 BHK flats in Kharar");
    p.put("headline", "Visit today");
    p.put("callToAction", "LEARN_MORE");
    p.put("creativeMediaType", "image");
    p.put("creativeMediaId", "m1");
    p.put("creativeAlternateIds", List.of("m2", "m3"));
    p.put("creativeStoryIds", List.of("s1", "s2", "s3"));
    if (destination != null) p.put("leadDestination", destination);
    return p;
  }

  @Test
  void websiteLeadAd_threeDesignsEachWithStoriesImage() throws Exception {
    Map<String, Object> result = launch.approve(ORG, plan(null));

    assertThat(ads).hasSize(3);
    assertThat(ads).extracting(a -> a.get("adset_id")).containsOnly("adset1");
    assertThat(ads).extracting(a -> a.get("name")).containsExactly("Dev State ad", "Dev State ad - design 2", "Dev State ad - design 3");
    assertThat(creatives).hasSize(3).allSatisfy(c -> assertThat(c).containsKey("asset_feed_spec"));
    String first = String.valueOf(creatives.get(0).get("asset_feed_spec"));
    assertThat(first).contains("hash_m1.jpg").contains("hash_s1.jpg");
    assertThat(String.valueOf(creatives.get(2).get("asset_feed_spec"))).contains("hash_m3.jpg").contains("hash_s3.jpg");
    new ObjectMapper().readTree(first); // valid JSON
    assertThat(result.get("designs")).isEqualTo(3);
    assertThat(result.get("storiesVersion")).isEqualTo(true);
    assertThat(result.get("metaAdId")).isEqualTo("ad1");
  }

  @Test
  void storiesRefusedByMeta_stillPublishesEveryDesignAsAPlainAd() throws Exception {
    refuseStories = true;
    Map<String, Object> result = launch.approve(ORG, plan(null));

    assertThat(ads).hasSize(3);
    assertThat(creatives).hasSize(3).allSatisfy(c -> assertThat(c).doesNotContainKey("asset_feed_spec"));
    assertThat(String.valueOf(creatives.get(1).get("object_story_spec"))).contains("hash_m2.jpg");
    assertThat(result.get("storiesVersion")).isEqualTo(false);
    // Asked Meta once, then stopped trying for the other designs.
    verify(graph, never()).uploadAdImage(anyString(), anyString(), anyString(), eq("s2.jpg"));
    verify(graph, never()).deleteObject(anyString(), anyString());
  }

  @Test
  void whatsappAd_testsDesignsButNeverUsesUndocumentedStoriesRules() throws Exception {
    Map<String, Object> p = plan("whatsapp");
    p.put("whatsappGreeting", "Hi! Thanks for your interest in Dev State.");
    Map<String, Object> result = launch.approve(ORG, p);

    assertThat(ads).hasSize(3);
    assertThat(creatives).allSatisfy(c -> {
      assertThat(c).doesNotContainKey("asset_feed_spec");
      assertThat(String.valueOf(c.get("object_story_spec"))).contains("page_welcome_message");
    });
    verify(graph, never()).uploadAdImage(anyString(), anyString(), anyString(), eq("s1.jpg"));
    assertThat(result.get("storiesVersion")).isEqualTo(false);
  }

  @Test
  void singlePhotoStillMakesOneAd() throws Exception {
    Map<String, Object> p = plan(null);
    p.remove("creativeAlternateIds");
    p.remove("creativeStoryIds");
    Map<String, Object> result = launch.approve(ORG, p);

    assertThat(ads).hasSize(1);
    assertThat(ads.get(0).get("name")).isEqualTo("Dev State ad");
    assertThat(creatives.get(0)).doesNotContainKey("asset_feed_spec");
    assertThat(result.get("designs")).isEqualTo(1);
  }

  @Test
  void activatingTurnsOnEveryDesignInTheAdSet() throws Exception {
    when(leads.findLaunchPlan(ORG, "camp1"))
        .thenReturn(Optional.of(Map.of("metaAdsetId", "adset1", "metaAdId", "ad1")));
    when(graph.getObject(eq("adset1"), anyString(), anyString()))
        .thenReturn(new ObjectMapper().readTree("{\"ads\":{\"data\":[{\"id\":\"ad1\"},{\"id\":\"ad2\"},{\"id\":\"ad3\"}]}}"));

    launch.setCampaignStatus(ORG, "camp1", "ACTIVE", true);

    for (String id : List.of("adset1", "ad1", "ad2", "ad3", "camp1")) {
      verify(graph).updateObject(eq(id), anyString(), eq(Map.of("status", "ACTIVE")));
    }
  }

  @Test
  void activatingStillWorksWhenMetaCannotListTheAds() throws Exception {
    when(leads.findLaunchPlan(ORG, "camp1"))
        .thenReturn(Optional.of(Map.of("metaAdsetId", "adset1", "metaAdId", "ad1")));
    when(graph.getObject(eq("adset1"), anyString(), anyString())).thenThrow(new IllegalStateException("boom"));

    launch.setCampaignStatus(ORG, "camp1", "ACTIVE", true);

    verify(graph).updateObject(eq("ad1"), anyString(), eq(Map.of("status", "ACTIVE")));
    verify(graph).updateObject(eq("camp1"), anyString(), eq(Map.of("status", "ACTIVE")));
  }
}
