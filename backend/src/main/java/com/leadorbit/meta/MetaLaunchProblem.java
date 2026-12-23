package com.leadorbit.meta;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A launch failure explained for a non-technical user: a plain-language message, which wizard
 * step fixes it, and the raw Meta details kept separately for support.
 */
public class MetaLaunchProblem extends RuntimeException {

  /**
   * Wizard area that fixes the problem: audience, schedule, budget, creative, meta, whatsapp,
   * whatsapp_business, lead_terms, instant_form, ad_rules, or none.
   */
  private final String fix;

  private final String technical;

  public MetaLaunchProblem(String message, String fix, String technical, Throwable cause) {
    super(message, cause);
    this.fix = fix;
    this.technical = technical;
  }

  public String fix() {
    return fix;
  }

  public String technical() {
    return technical;
  }

  /** "Meta act_123/adsets: Some text [Title] (code=100 subcode=1487756)" → parts. */
  private static final Pattern META_ERROR =
      Pattern.compile(
          "^Meta [^:]+:\\s*(.*?)\\s*(?:\\[[^\\]]*\\])?\\s*(\\(code=\\d+(?: subcode=\\d+)?\\))?\\s*$",
          Pattern.DOTALL);

  private static final String LEFTOVER_NOTE = " — Note: an empty paused campaign may remain";

  public static MetaLaunchProblem from(Exception e) {
    String raw = e.getMessage() == null ? "" : e.getMessage();
    String leftover = "";
    int note = raw.indexOf(LEFTOVER_NOTE);
    if (note >= 0) {
      leftover = raw.substring(note + " — ".length()).trim();
      raw = raw.substring(0, note);
    }
    boolean fromMeta = raw.startsWith("Meta ");
    String metaText = raw;
    String codes = "";
    if (fromMeta) {
      Matcher m = META_ERROR.matcher(raw);
      if (m.matches()) {
        metaText = m.group(1).trim();
        codes = m.group(2) == null ? "" : m.group(2);
      }
    }
    String lower = raw.toLowerCase(Locale.ROOT);
    String fix;
    String message;
    if (lower.contains("subcode=2446885")
        || (lower.contains("whatsapp") && lower.contains("personal"))) {
      // The Page's linked number is on the regular WhatsApp app, not WhatsApp Business.
      fix = "whatsapp_business";
      message =
          "Your Facebook Page is linked to a personal WhatsApp number. Meta's WhatsApp ads only work"
              + " with a WhatsApp Business number.";
    } else if (lower.contains("whatsapp")) {
      fix = "whatsapp";
      message =
          fromMeta
              ? "Meta couldn't set up the WhatsApp ad. " + metaText
              : raw;
    } else if (lower.contains("leadgen_forms") && !lower.contains("permission")) {
      // Only the word "terms": a bare "tos" also matches words like "photos".
      boolean terms = lower.contains("terms");
      fix = terms ? "lead_terms" : "instant_form";
      message =
          terms
              ? "Accept Meta's Lead Ads terms for your Facebook Page, then publish again."
              : "Meta couldn't create the Instant Form. " + metaText;
    } else if (lower.contains("custom age")
        || lower.contains("2909035")
        || lower.contains("was not applied to the ad set")
        || lower.contains("did not keep interests")
        || lower.contains("detailed targeting")) {
      fix = "audience";
      message =
          fromMeta
              ? "Meta did not put the saved age on the ad set. " + metaText
              : raw;
    } else if (lower.contains("subcode=1487756") || lower.contains("overlap")) {
      fix = "audience";
      message =
          "Two of your audience locations overlap. Remove or shrink one location in Audience &"
              + " location, then publish again.";
    } else if (lower.contains("subcode=1815946") || (fromMeta && lower.contains("radius"))) {
      fix = "audience";
      message =
          "Meta can't use one of your location circles. Try a smaller radius or a different"
              + " location in Audience & location.";
    } else if (lower.contains("lifetime budget")
        || lower.contains("24 hours")
        || lower.contains("end time")
        || lower.contains("start time")
        || lower.contains("end_time")
        || lower.contains("start_time")
        || lower.contains("campaign start")
        || lower.contains("campaign end")
        || lower.contains("at least 1 hour")) {
      fix = "schedule";
      message = fromMeta ? "Meta didn't accept the campaign dates. " + metaText : raw;
    } else if (lower.contains("budget")) {
      fix = "budget";
      message = fromMeta ? "Meta didn't accept the budget. " + metaText : raw;
    } else if (lower.contains("token")
        || lower.contains("connect meta")
        || lower.contains("reconnect")
        || lower.contains("meta connection")
        || lower.contains("pixel")
        || lower.contains("ad account")
        || lower.contains("select ad account")
        || lower.contains("permission")) {
      fix = "meta";
      message = fromMeta ? "Your Meta connection needs attention. " + metaText : raw;
    } else if (lower.contains("adimages")
        || lower.contains("advideos")
        || lower.contains("adcreatives")
        || lower.contains("video")
        || lower.contains("image")) {
      fix = "creative";
      message = fromMeta ? "Meta couldn't use your photo or video. " + metaText : raw;
    } else {
      fix = "none";
      message =
          fromMeta
              ? "Meta couldn't create the campaign. " + (metaText.isBlank() ? "" : metaText)
              : raw;
    }
    if (fromMeta && leftover.isEmpty()) {
      message = message.trim() + " Nothing was created in your ad account.";
    } else if (!leftover.isEmpty()) {
      message = message.trim() + " " + leftover;
    }
    String technical = fromMeta ? (metaText + " " + codes).trim() : "";
    return new MetaLaunchProblem(message.trim(), fix, technical, e);
  }
}
