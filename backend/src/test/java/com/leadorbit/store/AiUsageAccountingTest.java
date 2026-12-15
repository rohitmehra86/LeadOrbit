package com.leadorbit.store;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@ActiveProfiles("local")
@TestPropertySource(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:lo_usage_acct;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
      "leadorbit.api-auth-required=true",
      "leadorbit.token-encryption-key=test-token-encryption-key-32b!!"
    })
class AiUsageAccountingTest {

  @Autowired AiUsageStore usage;
  @Autowired JdbcTemplate jdbc;

  @Test
  void idempotentKeyPreventsDuplicateDeduction() {
    String org = "org-usage-" + System.nanoTime();
    String key = "usage-job-1";
    assertThat(
            usage.recordExtended(
                org,
                "u1",
                "avatar_video",
                "heygen",
                "avatar_video",
                0,
                0,
                0,
                1,
                null,
                true,
                "first",
                0.5,
                null,
                "estimate",
                key))
        .isTrue();
    assertThat(
            usage.recordExtended(
                org,
                "u1",
                "avatar_video",
                "heygen",
                "avatar_video",
                0,
                0,
                0,
                1,
                null,
                true,
                "retry",
                0.5,
                null,
                "estimate",
                key))
        .isFalse();
    Integer n =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM lo_ai_usage WHERE org_id = ? AND idempotency_key = ?",
            Integer.class,
            org,
            key);
    assertThat(n).isEqualTo(1);
  }

  @Test
  void separatesEstimateFromActualCost() {
    String org = "org-usage-cost-" + System.nanoTime();
    usage.recordExtended(
        org,
        "u1",
        "video_generate",
        "gemini",
        "gemini-omni",
        0,
        0,
        0,
        1,
        null,
        true,
        "job",
        0.56,
        0.48,
        "provider",
        "usage-cost-1");
    var row =
        jdbc.queryForMap(
            """
            SELECT estimated_cost_usd, actual_cost_usd, cost_source
            FROM lo_ai_usage WHERE org_id = ? AND idempotency_key = ?
            """,
            org,
            "usage-cost-1");
    assertThat(((Number) row.get("estimated_cost_usd")).doubleValue()).isEqualTo(0.56);
    assertThat(((Number) row.get("actual_cost_usd")).doubleValue()).isEqualTo(0.48);
    assertThat(row.get("cost_source")).isEqualTo("provider");
  }

  @Test
  void redactsApiKeysAndUrlsFromDetail() {
    String redacted =
        AiUsageStore.redactSensitive(
            "failed bearer sk-abc123 https://cdn.example/private/video.mp4?token=sekrit");
    assertThat(redacted).doesNotContain("sk-abc123");
    assertThat(redacted).doesNotContain("https://");
    assertThat(redacted).contains("[REDACTED]");
    assertThat(redacted).contains("[url-redacted]");
  }
}
