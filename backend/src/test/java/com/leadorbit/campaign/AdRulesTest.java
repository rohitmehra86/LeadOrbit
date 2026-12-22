package com.leadorbit.campaign;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AdRulesTest {

  private static List<String> rules(String text) {
    return AdRules.blocking(Map.of("Offer", text)).stream().map(AdRules.Hit::rule).toList();
  }

  @Test
  void blocksMisleadingAndDiscriminatoryPhrases() {
    assertThat(rules("Guaranteed returns of 12%")).containsExactly("guaranteed_returns");
    assertThat(rules("pakka rental income")).containsExactly("guaranteed_returns");
    assertThat(rules("Double your money")).containsExactly("double_money");
    assertThat(rules("100% safe investment")).containsExactly("risk_free");
    assertThat(rules("Only for Jains")).containsExactly("discrimination");
    assertThat(rules("No bachelors please")).containsExactly("discrimination");
  }

  @Test
  void allowsOrdinaryPropertyText() {
    for (String t :
        List.of(
            "Free modular kitchen till 31 Dec",
            "Perfect for families",
            "RERA registered · Clear title",
            "Best location in Kharar",
            "No brokerage")) {
      assertThat(rules(t)).as(t).isEmpty();
    }
  }

  @Test
  void readsWhatsAppTextsOnlyForWhatsAppAds() {
    Map<String, Object> brief = new LinkedHashMap<>();
    brief.put("project", "VRS Greens");
    brief.put("offer", "");
    brief.put("waGreeting", "Assured returns!");
    brief.put("waQuestions", List.of("Price?", "Zero risk?"));
    brief.put("leadDestination", "website");
    assertThat(AdRules.blocking(AdRules.briefTexts(brief))).isEmpty();

    brief.put("leadDestination", "whatsapp");
    List<AdRules.Hit> hits = AdRules.blocking(AdRules.briefTexts(brief));
    assertThat(hits).extracting(AdRules.Hit::field).containsExactly("WhatsApp greeting", "WhatsApp question 2");
  }

  @Test
  void readsEditedAdCopy() {
    Map<String, Object> brief = new LinkedHashMap<>();
    brief.put("project", "Chirag Premium Heights");
    brief.put("copyEdits", Map.of("A", Map.of("primaryText", "Guaranteed returns in Shimla")));
    List<AdRules.Hit> hits = AdRules.blocking(AdRules.briefTexts(brief));
    assertThat(hits).extracting(AdRules.Hit::rule).contains("guaranteed_returns");
  }

  @Test
  void messageNamesTheFieldAndPhrase() {
    List<AdRules.Hit> hits = AdRules.blocking(Map.of("Offer", "Assured returns, zero risk"));
    assertThat(AdRules.message(hits))
        .startsWith("Offer says \"Assured returns\"")
        .contains("(and 1 more)");
    assertThat(AdRules.message(List.of())).isNull();
  }
}
