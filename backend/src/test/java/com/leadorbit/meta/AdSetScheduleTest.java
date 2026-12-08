package com.leadorbit.meta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AdSetScheduleTest {

  /** 8 Dec 2026, 10:00 IST. */
  static final Instant NOW = Instant.parse("2026-12-08T04:30:00Z");

  private static Map<String, Object> plan(Object... kv) {
    Map<String, Object> m = new HashMap<>();
    for (int i = 0; i < kv.length; i += 2) {
      m.put((String) kv[i], kv[i + 1]);
    }
    return m;
  }

  @Test
  void futureWindowIsSentAsIstTimestamps() {
    var s =
        MetaLaunchService.adSetSchedule(
            plan("startDate", "2026-12-10", "startTime", "09:30", "endDate", "2027-01-09", "endTime", "21:00"),
            NOW);
    assertThat(s.lifetime()).isFalse();
    assertThat(s.startTime()).isEqualTo("2026-12-10T09:30:00+05:30");
    assertThat(s.endTime()).isEqualTo("2027-01-09T21:00:00+05:30");
  }

  @Test
  void pastStartIsOmittedSoMetaStartsOnActivation() {
    var s = MetaLaunchService.adSetSchedule(plan("startDate", "2026-12-08", "startTime", "09:00"), NOW);
    assertThat(s.startTime()).isNull();
    assertThat(s.endTime()).isNull(); // daily budget, no end: runs until paused
  }

  @Test
  void lifetimeBudgetNeedsAnEnd() {
    assertThatThrownBy(
            () -> MetaLaunchService.adSetSchedule(plan("budgetType", "lifetime", "startDate", "2026-12-10"), NOW))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("lifetime budget needs an end date");
    var s =
        MetaLaunchService.adSetSchedule(
            plan("budgetType", "lifetime", "startDate", "2026-12-10", "endDate", "2026-12-20"), NOW);
    assertThat(s.lifetime()).isTrue();
    assertThat(s.endTime()).isEqualTo("2026-12-20T21:00:00+05:30"); // default end time
  }

  @Test
  void rejectsPastEndTooShortWindowsAndBadInput() {
    assertThatThrownBy(
            () -> MetaLaunchService.adSetSchedule(plan("endDate", "2026-12-08", "endTime", "09:00"), NOW))
        .hasMessageContaining("already passed");
    // Meta: daily_budget only for ad sets running longer than 24 hours.
    assertThatThrownBy(
            () ->
                MetaLaunchService.adSetSchedule(
                    plan("startDate", "2026-12-10", "startTime", "10:00", "endDate", "2026-12-11", "endTime", "10:00"),
                    NOW))
        .hasMessageContaining("more than 24 hours");
    assertThat(
            MetaLaunchService.adSetSchedule(
                    plan("startDate", "2026-12-10", "startTime", "10:00", "endDate", "2026-12-11", "endTime", "10:01"),
                    NOW)
                .endTime())
        .isEqualTo("2026-12-11T10:01:00+05:30");
    // Lifetime: short runs are fine, but not under an hour.
    assertThatThrownBy(
            () ->
                MetaLaunchService.adSetSchedule(
                    plan("budgetType", "lifetime", "startDate", "2026-12-10", "startTime", "10:00",
                        "endDate", "2026-12-10", "endTime", "10:30"),
                    NOW))
        .hasMessageContaining("at least 1 hour");
    assertThatThrownBy(() -> MetaLaunchService.adSetSchedule(plan("startDate", "10/12/2026"), NOW))
        .hasMessageContaining("Invalid campaign start");
  }
}
