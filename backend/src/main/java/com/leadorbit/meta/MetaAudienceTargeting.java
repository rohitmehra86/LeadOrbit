package com.leadorbit.meta;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Wizard age, gender and income choices, and whether Meta will accept them on this campaign.
 *
 * <p>LeadOrbit real-estate launches declare {@code HOUSING}. Meta applies Housing audience
 * restrictions — fixed ages 18–65+, all genders, no demographic targeting — when the advertiser is
 * in the United States or the ads reach the United States, Canada, or Europe. Those campaigns must
 * not send a custom age; Meta rejects it with error 2909035, "Custom Age Selection Is Not
 * Available".
 *
 * <p>India campaigns that stay inside India are outside that enforcement area. The saved min/max
 * age is sent so Ads Manager can show it. Gender and income stay off the Housing payload.
 */
public final class MetaAudienceTargeting {

  public static final int AGE_MIN = 18;
  public static final int AGE_MAX = 65;

  /**
   * Audience countries where a declared Housing campaign cannot use a custom age. Meta's Housing
   * docs name the United States, Canada, and Europe. ISO codes cover the EU, EEA, UK, and
   * Switzerland.
   */
  static final Set<String> HOUSING_AGE_LOCKED_COUNTRIES =
      Set.of(
          "US", "CA", "GB", "UK", "CH", "IS", "LI", "NO", "AT", "BE", "BG", "HR", "CY", "CZ", "DK",
          "EE", "FI", "FR", "DE", "GR", "HU", "IE", "IT", "LV", "LT", "LU", "MT", "NL", "PL", "PT",
          "RO", "SK", "SI", "ES", "SE");

  private MetaAudienceTargeting() {}

  public record Choice(int ageMin, int ageMax, String gender, String incomeBracket) {}

  public static Choice from(Map<String, Object> src) {
    if (src == null) {
      return new Choice(AGE_MIN, AGE_MAX, "all", "all");
    }
    int min = clampAge(src.get("ageMin"), AGE_MIN);
    int max = clampAge(src.get("ageMax"), AGE_MAX);
    if (min > max) {
      int swap = min;
      min = max;
      max = swap;
    }
    return new Choice(min, max, genderOf(src.get("gender")), incomeOf(src.get("incomeBracket")));
  }

  public static void copyOnto(Map<String, Object> dest, Map<String, Object> src) {
    Choice c = from(src);
    dest.put("ageMin", c.ageMin());
    dest.put("ageMax", c.ageMax());
    dest.put("gender", c.gender());
    dest.put("incomeBracket", c.incomeBracket());
    dest.put("detailedTargeting", interests(src));
  }

  /**
   * Detailed-targeting interests saved on the draft. Each item needs a numeric Meta id and a name.
   * Invalid rows are dropped. At most 25 interests are kept.
   */
  public static List<Map<String, String>> interests(Map<String, Object> src) {
    List<Map<String, String>> out = new java.util.ArrayList<>();
    if (src == null || !(src.get("detailedTargeting") instanceof List<?> list)) {
      return out;
    }
    java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();
    for (Object item : list) {
      if (out.size() >= 25 || !(item instanceof Map<?, ?> row)) {
        continue;
      }
      String id = row.get("id") == null ? "" : String.valueOf(row.get("id")).trim();
      String name = row.get("name") == null ? "" : String.valueOf(row.get("name")).trim();
      if (!id.matches("[0-9]{1,25}") || name.isBlank() || !seen.add(id)) {
        continue;
      }
      Map<String, String> saved = new LinkedHashMap<>();
      saved.put("id", id);
      saved.put("name", name.length() > 120 ? name.substring(0, 120) : name);
      out.add(saved);
    }
    return out;
  }

  /**
   * Detailed targeting follows the same Housing geography as custom age. India audiences can
   * receive interests. United States, Canada, and Europe Housing audiences cannot.
   */
  public static boolean detailedTargetingAllowed(boolean housingCategory, String country) {
    return customAgeAllowed(housingCategory, country);
  }

  /** True when Meta refused a Housing audience field, including custom age or detailed targeting. */
  public static boolean housingAudienceRejected(String message) {
    if (customAgeRejected(message)) {
      return true;
    }
    if (message == null || message.isBlank()) {
      return false;
    }
    String lower = message.toLowerCase(Locale.ROOT);
    return lower.contains("detailed targeting")
        || lower.contains("interest selection is not available");
  }

  /** Housing campaigns must not send gender or income; Meta rejects those fields where restricted. */
  public static boolean demographicsAllowed(boolean housingCategory) {
    return !housingCategory;
  }

  /**
   * Custom min/max age can be sent when Housing is off, or when the Housing campaign's audience
   * country is outside the United States, Canada, and Europe.
   */
  public static boolean customAgeAllowed(boolean housingCategory, String country) {
    return !housingAgeLocked(housingCategory, country);
  }

  public static boolean housingAgeLocked(boolean housingCategory, String country) {
    if (!housingCategory) {
      return false;
    }
    String code = country == null ? "" : country.trim().toUpperCase(Locale.ROOT);
    return HOUSING_AGE_LOCKED_COUNTRIES.contains(code);
  }

  /** True when the dealer narrowed the open 18–65+ range. */
  public static boolean narrowedAge(Choice choice) {
    return choice != null && (choice.ageMin() > AGE_MIN || choice.ageMax() < AGE_MAX);
  }

  /**
   * Meta error 2909035 and the matching user text when a Housing ad set asks for a custom age.
   * The documented summary is "Custom Age Selection Is Not Available".
   */
  public static boolean customAgeRejected(String message) {
    if (message == null || message.isBlank()) {
      return false;
    }
    String lower = message.toLowerCase(Locale.ROOT);
    return lower.contains("2909035")
        || lower.contains("custom age selection is not available")
        || lower.contains("custom age");
  }

  /**
   * Income is Meta detailed targeting. It is usable only when housing restrictions are off and the
   * campaign geo is India, where Household income (India) bands exist. The numeric id is resolved
   * from the ad account at publish time; this method only says whether a lookup is worth doing.
   */
  public static boolean incomeLookupAllowed(boolean housingCategory, String country, String incomeBracket) {
    return demographicsAllowed(housingCategory)
        && "IN".equalsIgnoreCase(country == null ? "" : country.trim())
        && incomeBracket != null
        && !incomeBracket.isBlank()
        && !"all".equalsIgnoreCase(incomeBracket.trim());
  }

  /** True when a Targeting Search name is the India household-income band for this wizard choice. */
  public static boolean matchesIndiaIncome(String incomeBracket, String metaName) {
    if (metaName == null || incomeBracket == null) {
      return false;
    }
    String name = metaName.toLowerCase(Locale.ROOT);
    if (!name.contains("india") || !name.contains("income")) {
      return false;
    }
    return switch (incomeBracket.trim().toLowerCase(Locale.ROOT)) {
      case "in_top_10" -> name.contains("top 10");
      case "in_11_20" -> name.contains("11") && name.contains("20");
      case "in_21_30" -> name.contains("21") && name.contains("30");
      case "in_31_40" -> name.contains("31") && name.contains("40");
      case "in_41_50" -> name.contains("41") && name.contains("50");
      case "in_lower_50" -> name.contains("lower") && name.contains("50");
      default -> false;
    };
  }

  public static String resolveIncomeId(String incomeBracket, List<Map<String, String>> options) {
    if (options == null) {
      return null;
    }
    for (Map<String, String> opt : options) {
      if (opt == null) {
        continue;
      }
      if (matchesIndiaIncome(incomeBracket, opt.get("name"))) {
        String id = opt.get("id");
        if (id != null && id.matches("[0-9]{5,20}")) {
          return id;
        }
      }
    }
    return null;
  }

  static Map<String, Object> asMap(Choice c) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("ageMin", c.ageMin());
    m.put("ageMax", c.ageMax());
    m.put("gender", c.gender());
    m.put("incomeBracket", c.incomeBracket());
    return m;
  }

  private static int clampAge(Object raw, int fallback) {
    if (raw == null) {
      return fallback;
    }
    try {
      int n = raw instanceof Number num ? num.intValue() : Integer.parseInt(String.valueOf(raw).trim());
      return Math.min(AGE_MAX, Math.max(AGE_MIN, n));
    } catch (Exception e) {
      return fallback;
    }
  }

  private static String genderOf(Object raw) {
    String g = raw == null ? "" : String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
    return "male".equals(g) || "female".equals(g) ? g : "all";
  }

  private static String incomeOf(Object raw) {
    String v = raw == null ? "" : String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
    return switch (v) {
      case "in_top_10", "in_11_20", "in_21_30", "in_31_40", "in_41_50", "in_lower_50" -> v;
      default -> "all";
    };
  }
}
