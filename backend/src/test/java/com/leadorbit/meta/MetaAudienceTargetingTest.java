package com.leadorbit.meta;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MetaAudienceTargetingTest {

  @Test
  void housingNeverAllowsAgeGenderOrIncome() {
    assertThat(MetaAudienceTargeting.demographicsAllowed(true)).isFalse();
    assertThat(MetaAudienceTargeting.incomeLookupAllowed(true, "IN", "in_top_10")).isFalse();
  }

  @Test
  void indiaIncomeLookupOnlyWhenHousingIsOffAndABandIsChosen() {
    assertThat(MetaAudienceTargeting.incomeLookupAllowed(false, "IN", "in_top_10")).isTrue();
    assertThat(MetaAudienceTargeting.incomeLookupAllowed(false, "IN", "all")).isFalse();
    assertThat(MetaAudienceTargeting.incomeLookupAllowed(false, "US", "in_top_10")).isFalse();
  }

  @Test
  void matchesIndiaHouseholdIncomeNamesFromTargetingSearch() {
    assertThat(MetaAudienceTargeting.matchesIndiaIncome("in_top_10", "Household income (India): Top 10%"))
        .isTrue();
    assertThat(MetaAudienceTargeting.matchesIndiaIncome("in_11_20", "Household income (India): 11-20%"))
        .isTrue();
    assertThat(
            MetaAudienceTargeting.matchesIndiaIncome(
                "in_lower_50", "Household income (India): Lower than 50%"))
        .isTrue();
    assertThat(MetaAudienceTargeting.matchesIndiaIncome("in_top_10", "Household income: top 10% of ZIP codes (US)"))
        .isFalse();
  }

  @Test
  void resolveIncomeIdUsesTheAccountSearchResult() {
    String id =
        MetaAudienceTargeting.resolveIncomeId(
            "in_top_10",
            List.of(
                Map.of("id", "111", "name", "Household income: top 10% of ZIP codes (US)"),
                Map.of("id", "609998887776665", "name", "Household income (India): Top 10%")));
    assertThat(id).isEqualTo("609998887776665");
    assertThat(MetaAudienceTargeting.resolveIncomeId("in_top_10", List.of())).isNull();
  }

  @Test
  void allGendersIsTheDefaultAndUnknownValuesFallBackToIt() {
    assertThat(MetaAudienceTargeting.from(Map.of()).gender()).isEqualTo("all");
    assertThat(MetaAudienceTargeting.from(null).gender()).isEqualTo("all");
    assertThat(MetaAudienceTargeting.from(Map.of("gender", "all")).gender()).isEqualTo("all");
    java.util.Map<String, Object> saved = new java.util.LinkedHashMap<>();
    MetaAudienceTargeting.copyOnto(saved, Map.of("gender", "all"));
    assertThat(saved.get("gender")).isEqualTo("all");
  }

  @Test
  void clampsSavedAgesAndUnknownChoices() {
    MetaAudienceTargeting.Choice c =
        MetaAudienceTargeting.from(Map.of("ageMin", 12, "ageMax", 90, "gender", "other", "incomeBracket", "salary"));
    assertThat(c.ageMin()).isEqualTo(18);
    assertThat(c.ageMax()).isEqualTo(65);
    assertThat(c.gender()).isEqualTo("all");
    assertThat(c.incomeBracket()).isEqualTo("all");
  }
}
