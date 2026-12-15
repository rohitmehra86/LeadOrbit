package com.leadorbit.meta;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Meta Instant Form (lead ad) building blocks. The form opens inside Facebook/Instagram with the
 * person's name and phone filled in; submissions reach LeadOrbit through the Page's leadgen
 * webhook (MetaLeadgenIngestService). Form: POST /{page_id}/leadgen_forms with a Page token. Ad set:
 * destination_type ON_AD, optimization_goal LEAD_GENERATION, promoted_object {page_id}. Creative:
 * link https://fb.me/ and call_to_action value {lead_gen_form_id}.
 */
public final class MetaInstantForms {
  public static final String DESTINATION = "instant_form";
  /** Meta: for lead ads "the value associated with the link field can only be https://fb.me/". */
  public static final String LINK = "https://fb.me/";
  /** Lead ad call-to-action types Meta accepts on link_data. */
  static final Set<String> CTAS = Set.of("APPLY_NOW", "DOWNLOAD", "GET_QUOTE", "LEARN_MORE", "SIGN_UP", "SUBSCRIBE");
  public static final String TOS_URL = "https://www.facebook.com/ads/leadgen/tos";
  static final List<String> TIMELINE =
      List.of("Immediately", "Within 3 months", "In 3 to 6 months", "Just exploring");

  private MetaInstantForms() {}

  /** The wizard's call to action when Meta allows it on a lead ad, else Sign up. */
  public static String cta(String wanted) {
    String c = wanted == null ? "" : wanted.trim().toUpperCase(Locale.ROOT);
    return CTAS.contains(c) ? c : "SIGN_UP";
  }

  /** Hindi campaigns get a Hindi form (Meta's pre-defined questions follow the locale). */
  static String locale(String language) {
    return language != null && language.toLowerCase(Locale.ROOT).contains("hindi") ? "HI_IN" : "EN_US";
  }

  /**
   * Body for POST /{page_id}/leadgen_forms. Higher-intent form (review step before submit), shown
   * only to the ad's audience. The thank-you button opens a WhatsApp chat when a number is set.
   *
   * @param whatsappNumber wa.me digits (already normalized) or null
   * @param fallbackUrl the project's lead page, used for the thank-you button without WhatsApp
   */
  public static Map<String, Object> formBody(
      String formName,
      String projectName,
      String language,
      String privacyPolicyUrl,
      String whatsappNumber,
      String fallbackUrl) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("name", formName.length() > 100 ? formName.substring(0, 100) : formName);
    body.put("locale", locale(language));
    body.put("questions", questionsJson());
    body.put(
        "privacy_policy",
        "{\"url\":\"" + esc(privacyPolicyUrl) + "\",\"link_text\":\"Privacy policy\"}");
    body.put("is_optimized_for_quality", "true");
    body.put("block_display_for_non_targeted_viewer", "true");
    body.put("thank_you_page", thankYouJson(projectName, whatsappNumber, fallbackUrl));
    return body;
  }

  /** Name and phone (prefilled by Meta) plus one buying-timeline question for lead scoring. */
  static String questionsJson() {
    StringBuilder opts = new StringBuilder("[");
    for (int i = 0; i < TIMELINE.size(); i++) {
      if (i > 0) {
        opts.append(',');
      }
      opts.append("{\"key\":\"t").append(i + 1).append("\",\"value\":\"").append(esc(TIMELINE.get(i))).append("\"}");
    }
    opts.append(']');
    return "[{\"type\":\"FULL_NAME\",\"key\":\"full_name\"},"
        + "{\"type\":\"PHONE\",\"key\":\"phone_number\"},"
        + "{\"type\":\"CUSTOM\",\"key\":\"buy_timeline\",\"label\":\"When are you planning to buy?\",\"options\":"
        + opts
        + "}]";
  }

  static String thankYouJson(String projectName, String whatsappNumber, String fallbackUrl) {
    String project = projectName == null || projectName.isBlank() ? "the project" : projectName.strip();
    StringBuilder t = new StringBuilder("{");
    t.append("\"title\":\"Thanks! We'll call you soon.\"");
    t.append(",\"body\":\"").append(esc("Our team will contact you about " + project + ".")).append('"');
    t.append(",\"button_type\":\"VIEW_WEBSITE\"");
    if (whatsappNumber != null && !whatsappNumber.isBlank()) {
      String text = "Hi, I just enquired about " + project + ". Please share the details.";
      t.append(",\"button_text\":\"Chat on WhatsApp\"");
      t.append(",\"website_url\":\"https://wa.me/")
          .append(esc(whatsappNumber))
          .append("?text=")
          .append(esc(java.net.URLEncoder.encode(text, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20")))
          .append('"');
    } else {
      t.append(",\"button_text\":\"View project\"");
      t.append(",\"website_url\":\"").append(esc(fallbackUrl)).append('"');
    }
    return t.append('}').toString();
  }

  /** Image lead ad. */
  public static String linkData(
      String primary, String headline, String description, String cta, String imageHash, String imageUrl, String formId) {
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
    ld.append(",\"call_to_action\":{\"type\":\"")
        .append(cta(cta))
        .append("\",\"value\":{\"lead_gen_form_id\":\"")
        .append(esc(formId))
        .append("\"}}");
    return ld.append('}').toString();
  }

  /** Video lead ad (Meta's example puts the fb.me link inside call_to_action.value). */
  public static String videoData(
      String primary,
      String headline,
      String description,
      String cta,
      String videoId,
      String thumbHash,
      String thumbUrl,
      String formId) {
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
    vd.append(",\"call_to_action\":{\"type\":\"")
        .append(cta(cta))
        .append("\",\"value\":{\"link\":\"")
        .append(LINK)
        .append("\",\"lead_gen_form_id\":\"")
        .append(esc(formId))
        .append("\"}}");
    return vd.append('}').toString();
  }

  /** Meta's error plus the likely fix (lead ads terms not accepted for the Page, or permissions). */
  public static String explainFailure(String metaMessage) {
    String m = metaMessage == null || metaMessage.isBlank() ? "Meta could not create the Instant Form" : metaMessage;
    String lower = m.toLowerCase(Locale.ROOT);
    // Fix first: API errors are cut at 500 characters.
    if (lower.contains("terms") || lower.contains("tos")) {
      return "Accept Meta's Lead Ads terms for your Page at " + TOS_URL + ", then publish again. Meta said: " + m;
    }
    return "Instant Forms need Meta's Lead Ads terms accepted for your Page ("
        + TOS_URL
        + ") and Page permissions from Connect Meta. Accept the terms, reconnect Meta if asked, or choose"
        + " \"Lead form page\" in step 4. Meta said: "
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
