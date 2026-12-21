package com.leadorbit.meta;

import com.fasterxml.jackson.databind.JsonNode;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.MetaConnectionStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Comment inbox: comments people leave on the org's ads on Facebook, so dealers answer "price?"
 * and "location?" from LeadOrbit instead of opening Facebook.
 *
 * <p>Reading uses the Page token (pages_read_engagement). Replying needs pages_manage_engagement;
 * without it the reply fails with {@link NeedsPermission} and the UI offers "copy and reply on
 * Facebook" instead. Instagram comments need instagram_manage_comments and are not read yet.
 */
@Service
public class MetaCommentsService {

  private static final Logger log = LoggerFactory.getLogger(MetaCommentsService.class);

  public static final String REPLY_PERMISSION = "pages_manage_engagement";
  static final int MAX_CAMPAIGNS = 25;
  static final int MAX_REPLY = 1000;

  static final String CAMPAIGN_FIELDS = "name,ads.limit(10){id,creative{effective_object_story_id}}";
  static final String POST_FIELDS =
      "permalink_url,comments.order(reverse_chronological).limit(25)"
          + "{id,message,created_time,from{id,name},permalink_url,comment_count,"
          + "comments.limit(10){from{id}}}";

  /** Replying is not allowed with the current Meta login (missing pages_manage_engagement). */
  public static class NeedsPermission extends RuntimeException {
    public NeedsPermission(String message) {
      super(message);
    }
  }

  private final LeadStore leads;
  private final MetaConnectionStore connections;
  private final MetaGraphClient graph;

  public MetaCommentsService(LeadStore leads, MetaConnectionStore connections, MetaGraphClient graph) {
    this.leads = leads;
    this.connections = connections;
    this.graph = graph;
  }

  /**
   * Newest comments on the org's ads, newest first.
   *
   * @param onlyCampaignId a Meta campaign id to limit to, or null for all campaigns
   */
  public Map<String, Object> list(String orgId, String onlyCampaignId) {
    Map<String, Object> out = new LinkedHashMap<>();
    List<String> campaignIds = new ArrayList<>();
    for (LeadStore.LaunchPlan p : leads.listLaunchPlans(orgId)) {
      String id = p.metaCampaignId();
      if (id == null || id.isBlank() || id.startsWith("demo_")) continue;
      if (onlyCampaignId != null && !onlyCampaignId.equals(id)) continue;
      if (!campaignIds.contains(id)) campaignIds.add(id);
      if (campaignIds.size() >= MAX_CAMPAIGNS) break;
    }
    MetaConnectionStore.Connection conn = connection(orgId);
    if (conn == null || MetaDemoSupport.isDemoToken(conn.accessToken())) {
      out.put("live", false);
      out.put("items", demoItems(orgId, onlyCampaignId));
      out.put("demo", true);
      return out;
    }
    out.put("pageId", conn.pageId());
    if (campaignIds.isEmpty()) {
      out.put("live", true);
      out.put("items", List.of());
      return out;
    }
    String pageToken = pageToken(orgId, conn);
    if (pageToken == null) {
      out.put("live", false);
      out.put("items", List.of());
      out.put(
          "warning",
          "LeadOrbit can't read your Facebook Page yet. Open Integrations → Meta and reconnect, then"
              + " pick your Page.");
      return out;
    }

    // Campaign → its ads' post ids (each design is its own post with its own comments).
    Map<String, String> postToCampaign = new LinkedHashMap<>();
    Map<String, String> campaignNames = new LinkedHashMap<>();
    for (var e : readMany(campaignIds, conn.accessToken(), CAMPAIGN_FIELDS).entrySet()) {
      campaignNames.put(e.getKey(), e.getValue().path("name").asText(""));
      for (JsonNode ad : e.getValue().path("ads").path("data")) {
        String post = ad.path("creative").path("effective_object_story_id").asText("");
        if (!post.isBlank()) postToCampaign.putIfAbsent(post, e.getKey());
      }
    }
    List<Map<String, Object>> items = new ArrayList<>();
    Map<String, JsonNode> posts = readMany(new ArrayList<>(postToCampaign.keySet()), pageToken, POST_FIELDS);
    for (var e : posts.entrySet()) {
      String campaignId = postToCampaign.get(e.getKey());
      items.addAll(
          comments(e.getKey(), e.getValue(), conn.pageId(), campaignId, campaignNames.get(campaignId)));
    }
    items.sort(
        Comparator.comparing((Map<String, Object> m) -> String.valueOf(m.get("createdTime"))).reversed());
    out.put("live", true);
    out.put("items", items);
    if (posts.size() < postToCampaign.size()) {
      out.put("warning", "Some ads couldn't be read from Facebook right now. Try Refresh.");
    }
    return out;
  }

  /** Comments on one post, as shown in the inbox. Replies by the Page mark a comment answered. */
  static List<Map<String, Object>> comments(
      String postId, JsonNode post, String pageId, String campaignId, String campaignName) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (JsonNode c : post.path("comments").path("data")) {
      String fromId = c.path("from").path("id").asText("");
      if (pageId != null && pageId.equals(fromId)) continue; // the Page's own comment
      boolean replied = false;
      for (JsonNode r : c.path("comments").path("data")) {
        if (pageId != null && pageId.equals(r.path("from").path("id").asText(""))) replied = true;
      }
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("id", c.path("id").asText());
      m.put("postId", postId);
      m.put("campaignId", campaignId);
      m.put("campaignName", campaignName == null ? "" : campaignName);
      m.put("message", c.path("message").asText(""));
      // "from" is only shown to apps with Page access; fall back to a neutral label.
      m.put("fromName", c.path("from").path("name").asText(""));
      m.put("createdTime", iso(c.path("created_time").asText("")));
      m.put("replies", c.path("comment_count").asInt(0));
      m.put("replied", replied);
      String link = c.path("permalink_url").asText("");
      m.put("permalink", link.isBlank() ? post.path("permalink_url").asText("") : link);
      out.add(m);
    }
    return out;
  }

  /**
   * Posts a public reply under a comment as the Page. The comment must be on one of this org's ad
   * posts.
   */
  public Map<String, Object> reply(String orgId, String postId, String commentId, String message) {
    String text = message == null ? "" : message.trim();
    if (text.isEmpty()) throw new IllegalArgumentException("Write a reply first.");
    if (text.length() > MAX_REPLY) {
      throw new IllegalArgumentException("Keep the reply under " + MAX_REPLY + " characters.");
    }
    if (!belongsToPost(commentId, postId)) {
      throw new IllegalArgumentException("This comment isn't on one of your ads.");
    }
    MetaConnectionStore.Connection conn = connection(orgId);
    if (conn == null) throw new IllegalStateException("Connect Meta first (Integrations → Meta).");
    if (MetaDemoSupport.isDemoToken(conn.accessToken())) {
      return Map.of("ok", true, "demo", true, "id", "demo_reply");
    }
    if (conn.pageId() == null || !postId.startsWith(conn.pageId() + "_")) {
      throw new IllegalArgumentException("This comment isn't on your connected Facebook Page.");
    }
    String pageToken = pageToken(orgId, conn);
    if (pageToken == null) {
      throw new IllegalStateException("Reconnect Meta and pick your Page, then try again.");
    }
    try {
      String id = graph.createObject(commentId + "/comments", pageToken, Map.of("message", text));
      return Map.of("ok", true, "id", id);
    } catch (Exception e) {
      String raw = e.getMessage() == null ? "" : e.getMessage().toLowerCase(Locale.ROOT);
      if (isPermissionError(raw)) {
        throw new NeedsPermission(
            "LeadOrbit isn't allowed to reply on your Page yet. Copy the reply and post it on"
                + " Facebook for now.");
      }
      throw new IllegalStateException("Facebook didn't accept the reply: " + e.getMessage(), e);
    }
  }

  /** Comment ids look like "{postObjectId}_{commentId}"; post ids like "{pageId}_{postObjectId}". */
  static boolean belongsToPost(String commentId, String postId) {
    if (commentId == null || postId == null) return false;
    if (!commentId.matches("\\d+_\\d+") || !postId.matches("\\d+_\\d+")) return false;
    String postObject = postId.substring(postId.indexOf('_') + 1);
    return commentId.startsWith(postObject + "_");
  }

  static boolean isPermissionError(String lowerMessage) {
    // Graph codes 10 and 200-299 are permission errors (formatMetaError writes "(code=N ...").
    return lowerMessage.contains(REPLY_PERMISSION)
        || lowerMessage.matches("(?s).*\\(code=(10|2\\d\\d)[ )].*")
        || lowerMessage.contains("permission");
  }

  private Map<String, JsonNode> readMany(List<String> ids, String token, String fields) {
    Map<String, JsonNode> out = new LinkedHashMap<>();
    if (ids.isEmpty()) return out;
    try {
      JsonNode root = graph.getMany(ids, token, fields);
      for (String id : ids) if (root.has(id)) out.put(id, root.get(id));
      return out;
    } catch (Exception batchFailed) {
      for (String id : ids) {
        try {
          out.put(id, graph.getObject(id, token, fields));
        } catch (Exception e) {
          log.debug("comments: skip {}: {}", id, e.getMessage());
        }
      }
      return out;
    }
  }

  private MetaConnectionStore.Connection connection(String orgId) {
    try {
      return connections.findSecrets(orgId).orElse(null);
    } catch (Exception e) {
      return null;
    }
  }

  private String pageToken(String orgId, MetaConnectionStore.Connection conn) {
    try {
      var stored = connections.findPageAccessToken(orgId);
      if (stored.isPresent()) return stored.get();
      if (conn.pageId() == null || conn.pageId().isBlank()) return null;
      return graph.resolvePageAccessToken(conn.accessToken(), conn.pageId()).orElse(null);
    } catch (Exception e) {
      log.warn("comments: page token unavailable for org {}: {}", orgId, e.getMessage());
      return null;
    }
  }

  private static String iso(String metaTime) {
    if (metaTime.isBlank()) return "";
    try {
      return MetaCampaignEditService.parseInstant(metaTime).toString();
    } catch (IllegalArgumentException e) {
      return metaTime;
    }
  }

  /** Sample comments for demo mode, so the inbox can be tried without a live Page. */
  private List<Map<String, Object>> demoItems(String orgId, String onlyCampaignId) {
    Set<String> ids = new LinkedHashSet<>();
    for (LeadStore.LaunchPlan p : leads.listLaunchPlans(orgId)) {
      if (p.metaCampaignId() != null && !p.metaCampaignId().isBlank()) ids.add(p.metaCampaignId());
    }
    if (ids.isEmpty()) return List.of();
    String campaign = onlyCampaignId != null && ids.contains(onlyCampaignId) ? onlyCampaignId : ids.iterator().next();
    if (onlyCampaignId != null && !ids.contains(onlyCampaignId)) return List.of();
    Instant now = Instant.now();
    String[][] sample = {
      {"Rohit Sharma", "Price kitna hai 2 BHK ka?", "25"},
      {"Simran Kaur", "Location kahan hai exactly?", "70"},
      {"Amit Verma", "Interested. Please share brochure", "180"},
      {"Neha Gupta", "Can I visit the site this Sunday?", "600"},
    };
    List<Map<String, Object>> out = new ArrayList<>();
    for (int i = 0; i < sample.length; i++) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("id", "1000" + i + "_2000" + i);
      m.put("postId", "1_1000" + i);
      m.put("campaignId", campaign);
      m.put("campaignName", "Demo campaign");
      m.put("message", sample[i][1]);
      m.put("fromName", sample[i][0]);
      m.put("createdTime", now.minusSeconds(Long.parseLong(sample[i][2]) * 60).toString());
      m.put("replies", i == 3 ? 1 : 0);
      m.put("replied", i == 3);
      m.put("permalink", "");
      out.add(m);
    }
    return out;
  }
}
