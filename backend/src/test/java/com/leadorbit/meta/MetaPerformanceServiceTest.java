package com.leadorbit.meta;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MetaPerformanceServiceTest {

  private static final ObjectMapper JSON = new ObjectMapper();

  @Test
  void readsAnInsightsRowWithoutDoubleCountingLeads() throws Exception {
    JsonNode row =
        JSON.readTree(
            """
            {"impressions":"18400","reach":"9200","frequency":"2.0","spend":"3150.55",
             "inline_link_clicks":"236","inline_link_click_ctr":"1.2826","cpm":"171.2",
             "actions":[{"action_type":"lead","value":"12"},
                        {"action_type":"onsite_conversion.lead_grouped","value":"12"},
                        {"action_type":"onsite_conversion.messaging_conversation_started_7d","value":"5"},
                        {"action_type":"link_click","value":"236"}]}
            """);
    Map<String, Object> s = MetaPerformanceService.stats(row);
    assertThat(s)
        .containsEntry("impressions", 18400L)
        .containsEntry("reach", 9200L)
        .containsEntry("spend", 3150.55)
        .containsEntry("clicks", 236L)
        .containsEntry("ctr", 1.28)
        .containsEntry("metaLeads", 12L)
        .containsEntry("chats", 5L);
  }

  @Test
  void noDeliveryLeavesSpendUnknown() {
    Map<String, Object> s = MetaPerformanceService.stats(JSON.missingNode());
    assertThat(s).containsEntry("impressions", 0L).containsEntry("spend", null).containsEntry("metaLeads", 0L);
  }

  @Test
  void readsMetaSpendAndDoesNotInventItFromCpmOrBudget() throws Exception {
    JsonNode reported =
        JSON.readTree("{\"impressions\":\"190\",\"spend\":\"26.27\",\"cpm\":\"138.26\"}");
    assertThat(MetaPerformanceService.stats(reported)).containsEntry("spend", 26.27);

    JsonNode zero = JSON.readTree("{\"impressions\":\"190\",\"spend\":\"0\"}");
    assertThat(MetaPerformanceService.stats(zero)).containsEntry("spend", 0.0);

    JsonNode missingSpend = JSON.readTree("{\"impressions\":\"190\",\"cpm\":\"138.26\"}");
    assertThat(MetaPerformanceService.stats(missingSpend)).containsEntry("spend", null);
  }

  @Test
  void readsBudgetInRupeesAndLearningState() throws Exception {
    Map<String, Object> b =
        MetaPerformanceService.budget(
            JSON.readTree(
                """
                {"daily_budget":"50000","budget_remaining":"12000","end_time":"2026-12-30T21:00:00+0530",
                 "effective_status":"ACTIVE","learning_stage_info":{"status":"LEARNING"}}
                """));
    assertThat(b)
        .containsEntry("type", "daily")
        .containsEntry("amount", 500.0)
        .containsEntry("remaining", 120.0)
        .containsEntry("learning", "LEARNING")
        .containsEntry("endTime", "2026-12-30T15:30:00Z");
  }

  @Test
  void explainsAccountMoneyState() throws Exception {
    Map<String, Object> a =
        MetaPerformanceService.account(
            JSON.readTree(
                """
                {"currency":"INR","account_status":9,"amount_spent":"315000","spend_cap":"500000",
                 "balance":"80000","is_prepay_account":true,
                 "funding_source_details":{"display_string":"Available balance (₹1,234.50 INR)"}}
                """));
    assertThat(a)
        .containsEntry("status", "payment")
        .containsEntry("amountSpent", 3150.0)
        .containsEntry("spendCap", 5000.0)
        .containsEntry("spendCapLeft", 1850.0)
        .containsEntry("balanceDue", 800.0)
        .containsEntry("available", 1234.5)
        .containsEntry("hasPaymentMethod", true);
    assertThat((String) a.get("statusText")).contains("overdue");
  }

  @Test
  void noSpendCapAndCardFundingHaveNoAvailableBalance() throws Exception {
    Map<String, Object> a =
        MetaPerformanceService.account(
            JSON.readTree(
                """
                {"account_status":1,"amount_spent":"0","spend_cap":"0",
                 "funding_source_details":{"display_string":"Visa *1234"}}
                """));
    assertThat(a).containsEntry("status", "ok").containsEntry("spendCap", null).containsEntry("available", null);
    assertThat(MetaPerformanceService.prepaidAvailable("")).isNull();
  }

  @Test
  void splitsByPlatformAndDesign() throws Exception {
    var platforms =
        MetaPerformanceService.platformRows(
            JSON.readTree(
                """
                [{"publisher_platform":"facebook","impressions":"900","spend":"100",
                  "actions":[{"action_type":"lead","value":"3"}]},
                 {"publisher_platform":"instagram","impressions":"300","spend":"50"}]
                """));
    assertThat(platforms).extracting(m -> m.get("platform")).containsExactly("facebook", "instagram");
    assertThat(platforms.get(0)).containsEntry("metaLeads", 3L);

    var designs =
        MetaPerformanceService.designRows(
            JSON.readTree(
                """
                [{"id":"a1","name":"VRS - band","effective_status":"ACTIVE",
                  "creative":{"thumbnail_url":"https://x/t.jpg"},
                  "insights":{"data":[{"impressions":"500","spend":"80","inline_link_clicks":"9"}]}},
                 {"id":"a2","name":"VRS - split","creative":{"image_url":"https://x/i.jpg"}}]
                """));
    assertThat(designs.get(0)).containsEntry("imageUrl", "https://x/t.jpg").containsEntry("clicks", 9L);
    assertThat(designs.get(1)).containsEntry("imageUrl", "https://x/i.jpg").containsEntry("impressions", 0L);
  }
}
