package com.leadorbit.meta;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Several ad designs per campaign, and a separate Stories image.
 *
 * <p>Designs: each design becomes its own ad in the same ad set. Meta's delivery then favours the
 * design that brings the most results, so the dealer doesn't have to guess which one works.
 *
 * <p>Stories image: Meta's Placement Asset Customization (an {@code asset_feed_spec} with
 * placement rules) shows a 9:16 image in Stories and the 4:5 design in feeds. Meta documents it for
 * website destinations only, not for Instant Forms or WhatsApp, so the launch uses it only for
 * website lead ads and falls back to the plain single-image ad if Meta refuses it.
 */
public final class MetaAdVariants {
  private MetaAdVariants() {}

  /** Designs Meta tests per campaign (main + 2). */
  public static final int MAX_DESIGNS = 3;

  /**
   * Reads a list of media ids from the wizard payload (a JSON array or a comma-separated string).
   * With {@code keepBlanks} the positions are kept (Stories ids line up with designs), else blanks
   * and duplicates are dropped. At most {@code max} entries.
   */
  public static List<String> ids(Object raw, int max, boolean keepBlanks) {
    List<String> out = new ArrayList<>();
    Collection<?> items;
    if (raw instanceof Collection<?> c) {
      items = c;
    } else if (raw instanceof String s && !s.isBlank()) {
      items = List.of(s.split(",", -1));
    } else {
      return out;
    }
    for (Object o : items) {
      if (out.size() >= max) {
        break;
      }
      String id = o == null ? "" : String.valueOf(o).trim();
      // Media ids are UUID-like; anything else is ignored rather than passed to storage.
      if (!id.isEmpty() && !id.matches("[A-Za-z0-9_-]{1,64}")) {
        id = "";
      }
      if (id.isEmpty() && !keepBlanks) {
        continue;
      }
      if (!keepBlanks && out.contains(id)) {
        continue;
      }
      out.add(id);
    }
    return out;
  }

  /** Ad / creative name for design {@code index} (0-based): the first keeps the plain name. */
  public static String suffix(int index) {
    return index == 0 ? "" : " - design " + (index + 1);
  }

  /** object_story_spec with only the identities (the content lives in asset_feed_spec). */
  public static String identitySpec(String pageId, String igUserId) {
    StringBuilder spec = new StringBuilder("{\"page_id\":\"").append(esc(pageId)).append('"');
    if (igUserId != null && !igUserId.isBlank()) {
      spec.append(",\"instagram_user_id\":\"").append(esc(igUserId.trim())).append('"');
    }
    return spec.append('}').toString();
  }

  /**
   * asset_feed_spec for a website lead ad: the 4:5 design in feeds (and anywhere else), the 9:16
   * image in Facebook and Instagram Stories. Meta requires at least two rules; the last one, with
   * an empty spec, covers every other placement with the feed design.
   */
  public static String storiesAssetFeedSpec(
      String primary,
      String headline,
      String description,
      String cta,
      String landing,
      String feedHash,
      String storyHash) {
    StringBuilder s = new StringBuilder("{\"ad_formats\":[\"SINGLE_IMAGE\"]");
    s.append(",\"images\":[")
        .append("{\"hash\":\"").append(esc(feedHash)).append("\",\"adlabels\":[{\"name\":\"lo_feed\"}]},")
        .append("{\"hash\":\"").append(esc(storyHash)).append("\",\"adlabels\":[{\"name\":\"lo_story\"}]}]");
    s.append(",\"bodies\":[{\"text\":\"").append(esc(primary)).append("\"}]");
    s.append(",\"titles\":[{\"text\":\"").append(esc(headline)).append("\"}]");
    if (description != null && !description.isBlank()) {
      s.append(",\"descriptions\":[{\"text\":\"").append(esc(description)).append("\"}]");
    }
    s.append(",\"link_urls\":[{\"website_url\":\"").append(esc(landing)).append("\"}]");
    s.append(",\"call_to_action_types\":[\"").append(esc(cta)).append("\"]");
    s.append(",\"optimization_type\":\"PLACEMENT\"");
    s.append(",\"asset_customization_rules\":[")
        .append("{\"customization_spec\":{\"publisher_platforms\":[\"facebook\",\"instagram\"],")
        .append("\"facebook_positions\":[\"story\"],\"instagram_positions\":[\"story\"]},")
        .append("\"image_label\":{\"name\":\"lo_story\"}},")
        .append("{\"customization_spec\":{},\"image_label\":{\"name\":\"lo_feed\"}}]");
    return s.append('}').toString();
  }

  /** Ad ids from a Graph read of {@code <adset>?fields=ads.limit(25){id}}. */
  public static List<String> adIdsFrom(JsonNode adset) {
    List<String> out = new ArrayList<>();
    if (adset == null) {
      return out;
    }
    for (JsonNode ad : adset.path("ads").path("data")) {
      String id = ad.path("id").asText("");
      if (!id.isBlank() && !out.contains(id)) {
        out.add(id);
      }
    }
    return out;
  }

  private static String esc(String v) {
    if (v == null) {
      return "";
    }
    StringBuilder b = new StringBuilder(v.length() + 8);
    for (char c : v.toCharArray()) {
      switch (c) {
        case '"' -> b.append("\\\"");
        case '\\' -> b.append("\\\\");
        case '\n' -> b.append("\\n");
        case '\r' -> b.append("\\r");
        case '\t' -> b.append("\\t");
        default -> {
          if (c < 0x20) {
            b.append(String.format("\\u%04x", (int) c));
          } else {
            b.append(c);
          }
        }
      }
    }
    return b.toString();
  }
}
