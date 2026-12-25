package com.leadorbit.meta;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MetaAudienceTargetingTest {

  @Test
  void housingNeverAllowsGenderOrIncome() {
    assertThat(MetaAudienceTargeting.demographicsAllowed(true)).isFalse();
    assertThat(MetaAudienceTargeting.incomeLookupAllowed(true, "IN", "in_top_10")).isFalse();
  }

  @Test
  void indiaHousingMaySendCustomAgeAndUsHousingMayNot() {
    assertThat(MetaAudienceTargeting.customAgeAllowed(true, "IN")).isTrue();
    assertThat(MetaAudienceTargeting.customAgeAllowed(true, "US")).isFalse();
    assertThat(MetaAudienceTargeting.customAgeAllowed(true, "DE")).isFalse();
    assertThat(MetaAudienceTargeting.customAgeAllowed(false, "US")).isTrue();
    assertThat(MetaAudienceTargeting.customAgeRejected(
            "Meta act_1/adsets: Custom age selection is unavailable when running ads in this Special Ad Category. You must select the age range 18-65+ for your audience. [Custom Age Selection Is Not Available] (code=100 subcode=2909035)"))
        .isTrue();
  }

  @Test
  void indiaHousingTargetingSendsThirtyFiveAndExcludesUnknownWhatsAppAge() {
    String json =
        MetaLaunchService.buildTargetingJson(Map.of("ageMin", 35, "ageMax", 65), "IN", true);
    assertThat(json).contains("\"age_min\":35").contains("\"age_max\":65");
    assertThat(json).contains("\"user_age_unknown\":false");
    assertThat(json).contains("\"targeting_automation\":{\"advantage_audience\":0}");
    assertThat(json).doesNotContain("genders").doesNotContain("income");
    // The full 18-65 range leaves Meta's Advantage+ audience default alone.
    assertThat(MetaLaunchService.buildTargetingJson(Map.of("ageMin", 18, "ageMax", 65), "IN", true))
        .doesNotContain("targeting_automation");
  }

  @Test
  void savedInterestsAreKeptAndInvalidRowsDropped() {
    var saved =
        MetaAudienceTargeting.interests(
            Map.of(
                "detailedTargeting",
                List.of(
                    Map.of("id", "6003139266461", "name", "Property"),
                    Map.of("id", "nope", "name", "Bad"),
                    Map.of("id", "6003139266461", "name", "Property again"))));
    assertThat(saved).containsExactly(Map.of("id", "6003139266461", "name", "Property"));
    assertThat(MetaAudienceTargeting.detailedTargetingAllowed(true, "IN")).isTrue();
    assertThat(MetaAudienceTargeting.detailedTargetingAllowed(true, "US")).isFalse();
    assertThat(
            MetaAudienceTargeting.housingAudienceRejected(
                "Meta act_1/adsets: Detailed Targeting Selection Not Available (code=100 subcode=2909035)"))
        .isTrue();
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

  @Test
  void interestSearchRowsKeepMetaIdsAndStoredAdSetIdsAreReadBack() throws Exception {
    var root =
        new ObjectMapper()
            .readTree(
                """
                {"data":[
                  {"id":"6003139266461","name":"Property","path":["Interests","Real estate"],
                   "audience_size_lower_bound":44403,"audience_size_upper_bound":52219},
                  {"id":"bad","name":"Skip"}
                ]}
                """);
    var rows = MetaGraphClient.interestRows(root);
    assertThat(rows).hasSize(1);
    assertThat(rows.get(0).get("id")).isEqualTo("6003139266461");
    assertThat(rows.get(0).get("name")).isEqualTo("Property");
    var stored =
        new ObjectMapper()
            .readTree(
                "{\"flexible_spec\":[{\"interests\":[{\"id\":\"6003139266461\",\"name\":\"Property\"}]}]}");
    assertThat(MetaLaunchService.storedInterestIds(stored)).containsExactly("6003139266461");
  }
}
