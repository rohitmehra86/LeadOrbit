package com.leadorbit.meta;

import java.util.ArrayList;
import java.util.List;

/**
 * Click-to-WhatsApp ads (Marketing API "Ads that Click to WhatsApp"): the ad's button opens a
 * WhatsApp chat with the number linked to the customer's Facebook Page. Ad set: destination_type
 * WHATSAPP, optimization_goal CONVERSATIONS, promoted_object {page_id}. Creative: link
 * https://api.whatsapp.com/send, call to action WHATSAPP_MESSAGE, and a welcome message (greeting
 * plus up to three tap-to-send questions).
 */
public final class MetaWhatsAppAds {
  public static final String DESTINATION = "whatsapp";
  public static final String LINK = "https://api.whatsapp.com/send";
  static final int MAX_QUESTIONS = 3;
  static final int MAX_GREETING = 300;
  static final int MAX_QUESTION = 80;
  static final List<String> DEFAULT_QUESTIONS =
      List.of("What is the price?", "Please send the brochure", "I want a site visit");

  private MetaWhatsAppAds() {}

  /** The greeting shown when the chat opens; a friendly default naming the campaign. */
  public static String greeting(String raw, String campaignName) {
    String g = raw == null ? "" : raw.strip();
    if (g.isEmpty()) {
      g = "Hi! Thanks for your interest in " + campaignName.strip() + ". How can we help you?";
    }
    return g.length() > MAX_GREETING ? g.substring(0, MAX_GREETING).strip() : g;
  }

  /** Up to three non-blank, distinct questions; the defaults when none were given. */
  public static List<String> questions(Object raw) {
    List<String> out = new ArrayList<>();
    if (raw instanceof List<?> list) {
      for (Object o : list) {
        if (o == null) {
          continue;
        }
        String q = String.valueOf(o).strip();
        if (q.length() > MAX_QUESTION) {
          q = q.substring(0, MAX_QUESTION).strip();
        }
        if (!q.isEmpty() && !out.contains(q) && out.size() < MAX_QUESTIONS) {
          out.add(q);
        }
      }
    }
    return out.isEmpty() ? DEFAULT_QUESTIONS : List.copyOf(out);
  }

  /** page_welcome_message JSON (Meta's visual-editor format with ice breakers). */
  public static String welcomeMessage(String greeting, List<String> questions) {
    StringBuilder ice = new StringBuilder("[");
    for (int i = 0; i < questions.size(); i++) {
      if (i > 0) {
        ice.append(',');
      }
      ice.append("{\"title\":\"").append(esc(questions.get(i))).append("\"}");
    }
    ice.append(']');
    return "{\"type\":\"VISUAL_EDITOR\",\"version\":2,\"landing_screen_type\":\"welcome_message\","
        + "\"media_type\":\"text\",\"text_format\":{\"customer_action_type\":\"ice_breakers\","
        + "\"message\":{\"text\":\""
        + esc(greeting)
        + "\",\"ice_breakers\":"
        + ice
        + "}}}";
  }

  /** Image ad link_data. */
  public static String linkData(
      String primary,
      String headline,
      String description,
      String imageHash,
      String imageUrl,
      String welcomeMessage) {
    StringBuilder ld = new StringBuilder("{");
    ld.append("\"link\":\"").append(LINK).append('"');
    ld.append(",\"message\":\"").append(esc(primary)).append('"');
    ld.append(",\"name\":\"").append(esc(headline)).append('"');
    if (description != null && !description.isBlank()) {
      ld.append(",\"description\":\"").append(esc(description)).append('"');
    }
    if (imageHash != null && !imageHash.isBlank()) {
      ld.append(",\"image_hash\":\"").append(esc(imageHash)).append('"');
    } else if (imageUrl != null && !imageUrl.isBlank()) {
      ld.append(",\"picture\":\"").append(esc(imageUrl)).append('"');
    }
    ld.append(",\"page_welcome_message\":\"").append(esc(welcomeMessage)).append('"');
    ld.append(",\"call_to_action\":").append(callToAction());
    return ld.append('}').toString();
  }

  /** Video ad video_data. Meta requires a cover image: ours, else Meta's own thumbnail. */
  public static String videoData(
      String primary,
      String headline,
      String description,
      String videoId,
      String thumbHash,
      String thumbUrl,
      String welcomeMessage) {
    StringBuilder vd = new StringBuilder("{");
    vd.append("\"video_id\":\"").append(esc(videoId)).append('"');
    vd.append(",\"message\":\"").append(esc(primary)).append('"');
    vd.append(",\"title\":\"").append(esc(headline)).append('"');
    if (description != null && !description.isBlank()) {
      vd.append(",\"link_description\":\"").append(esc(description)).append('"');
    }
    if (thumbHash != null && !thumbHash.isBlank()) {
      vd.append(",\"image_hash\":\"").append(esc(thumbHash)).append('"');
    } else if (thumbUrl != null && !thumbUrl.isBlank()) {
      vd.append(",\"image_url\":\"").append(esc(thumbUrl)).append('"');
    }
    vd.append(",\"page_welcome_message\":\"").append(esc(welcomeMessage)).append('"');
    vd.append(",\"call_to_action\":").append(callToAction());
    return vd.append('}').toString();
  }

  static String callToAction() {
    return "{\"type\":\"WHATSAPP_MESSAGE\",\"value\":{\"app_destination\":\"WHATSAPP\",\"link\":\""
        + LINK
        + "\"}}";
  }

  /** Meta's error plus the most likely fix for WhatsApp ads. */
  public static String explainFailure(String metaMessage) {
    String m = metaMessage == null || metaMessage.isBlank() ? "Meta rejected the WhatsApp ad" : metaMessage;
    // Fix first: API errors are cut at 500 characters.
    return "For WhatsApp ads, link a WhatsApp number to your Facebook Page first (Page settings →"
        + " Linked accounts → WhatsApp), then publish again. Meta said: "
        + m;
  }

  private static String esc(String value) {
    if (value == null) {
      return "";
    }
    StringBuilder sb = new StringBuilder(value.length() + 8);
    for (char c : value.toCharArray()) {
      switch (c) {
        case '"' -> sb.append("\\\"");
        case '\\' -> sb.append("\\\\");
        case '\n' -> sb.append("\\n");
        case '\r' -> sb.append("\\r");
        case '\t' -> sb.append("\\t");
        default -> {
          if (c < 0x20) {
            sb.append(String.format("\\u%04x", (int) c));
          } else {
            sb.append(c);
          }
        }
      }
    }
    return sb.toString();
  }
}
