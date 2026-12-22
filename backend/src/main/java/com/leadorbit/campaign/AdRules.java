package com.leadorbit.campaign;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Server-side copy of the "block" rules in frontend {@code lib/adRules.ts}: text Meta rejects for
 * housing ads, or that Indian rules treat as misleading. Checked at launch so these phrases never
 * reach Meta, whatever the client sends. Keep the patterns in sync with the frontend.
 */
public final class AdRules {

  private AdRules() {}

  /** One blocked phrase: where it was, what matched, and the plain-language reason. */
  public record Hit(String rule, String field, String match, String why) {}

  private record Rule(String id, Pattern re, String why) {}

  private static final String RETURNS_WORDS =
      "returns?|profits?|rental(?: income)?|income|appreciation|growth|rent";

  private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;

  static final List<Rule> BLOCK_RULES =
      List.of(
          new Rule(
              "guaranteed_returns",
              Pattern.compile(
                  "\\b(?:guaranteed?|assured|fixed|confirmed|pakka|pakki)\\s+(?:"
                      + RETURNS_WORDS
                      + ")\\b|\\b(?:"
                      + RETURNS_WORDS
                      + ")\\s+(?:guaranteed?|assured)\\b",
                  FLAGS),
              "promising returns, rent or price growth is a misleading claim"),
          new Rule(
              "double_money",
              Pattern.compile(
                  "\\b(?:double|triple|2x|3x)\\s+(?:your\\s+)?(?:money|investment|paisa)\\b|\\bpaisa\\s+double\\b",
                  FLAGS),
              "\"double your money\" promises are treated as financial scams"),
          new Rule(
              "risk_free",
              Pattern.compile(
                  "\\b(?:100\\s*%\\s*(?:safe|secure|risk[\\s-]?free)|risk[\\s-]?free|zero[\\s-]?risk|no[\\s-]?risk)\\b",
                  FLAGS),
              "no property investment is risk-free"),
          new Rule(
              "discrimination",
              Pattern.compile(
                  "\\b(?:only|sirf|exclusively)\\s+(?:for\\s+)?(?:hindus?|muslims?|jains?|sikhs?|christians?|brahmins?|vegetarians?|veg(?:etarian)?\\s+families|punjabis?|marwaris?|bachelors?|families)\\b"
                      + "|\\bno\\s+(?:muslims?|hindus?|christians?|sikhs?|jains?|non[\\s-]?veg(?:etarians?)?|bachelors?|sc/?st)\\b"
                      + "|\\b(?:jain|hindu|muslim|sikh|christian|brahmin)\\s+(?:society|colony|community\\s+only)\\b"
                      + "|\\bveg(?:etarian)?\\s+only\\b",
                  FLAGS),
              "housing ads can't include or exclude people by religion, caste, food habit or family"
                  + " status"));

  /** Blocked phrases in the given labelled texts, at most one per rule per field. */
  public static List<Hit> blocking(Map<String, String> fields) {
    List<Hit> out = new ArrayList<>();
    for (Map.Entry<String, String> f : fields.entrySet()) {
      String text = f.getValue();
      if (text == null || text.isBlank()) continue;
      for (Rule r : BLOCK_RULES) {
        Matcher m = r.re().matcher(text);
        if (m.find()) out.add(new Hit(r.id(), f.getKey(), m.group().trim(), r.why()));
      }
    }
    return out;
  }

  /** The texts the dealer typed in the brief, labelled as the wizard labels them. */
  public static Map<String, String> briefTexts(Map<String, Object> brief) {
    Map<String, String> f = new LinkedHashMap<>();
    f.put("Project name", str(brief.get("project")));
    f.put("Developer", str(brief.get("developer")));
    f.put("Offer", str(brief.get("offer")));
    f.put("Landmarks", str(brief.get("landmarks")));
    if ("whatsapp".equals(str(brief.get("leadDestination")))) {
      f.put("WhatsApp greeting", str(brief.get("waGreeting")));
      if (brief.get("waQuestions") instanceof List<?> qs) {
        for (int i = 0; i < qs.size(); i++) {
          f.put("WhatsApp question " + (i + 1), str(qs.get(i)));
        }
      }
    }
    putCopy(f, "Ad text", brief.get("copyPrimaryText"));
    putCopy(f, "Headline", brief.get("copyHeadline"));
    putCopy(f, "Description", brief.get("copyDescription"));
    if (brief.get("copyEdits") instanceof Map<?, ?> edits) {
      for (Map.Entry<?, ?> e : edits.entrySet()) {
        if (!(e.getValue() instanceof Map<?, ?> one)) continue;
        String prefix = "Variant " + e.getKey() + " ";
        putCopy(f, prefix + "ad text", one.get("primaryText"));
        putCopy(f, prefix + "headline", one.get("headline"));
        putCopy(f, prefix + "description", one.get("description"));
      }
    }
    return f;
  }

  private static void putCopy(Map<String, String> fields, String label, Object value) {
    String text = str(value);
    if (!text.isBlank()) {
      fields.put(label, text);
    }
  }

  /** One user-facing sentence for the first blocked phrase, or null when nothing is blocked. */
  public static String message(List<Hit> hits) {
    if (hits.isEmpty()) return null;
    Hit h = hits.get(0);
    String more = hits.size() > 1 ? " (and " + (hits.size() - 1) + " more)" : "";
    return h.field()
        + " says \""
        + h.match()
        + "\": "
        + h.why()
        + ". Meta rejects this for property ads. Change the wording and publish again"
        + more
        + ".";
  }

  private static String str(Object o) {
    return o == null ? "" : String.valueOf(o);
  }
}
