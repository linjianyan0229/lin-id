package com.linyan.id.status;

import static com.linyan.id.status.StatusOverview.State.*;
import static org.assertj.core.api.Assertions.assertThat;

import com.linyan.id.status.StatusOverview.Sample;
import com.linyan.id.status.StatusOverview.State;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;

class StatusOverviewTest {
  private final Instant now = Instant.parse("2026-01-01T00:00:00Z");

  private Sample sample(int secondsAgo, State state, int latency) {
    return new Sample(
        now.minusSeconds(secondsAgo),
        state,
        latency,
        List.of(state, OPERATIONAL, OPERATIONAL, OPERATIONAL, NOT_CONFIGURED));
  }

  @Test
  void coldStartPreservesRealSamplesAndEmptyBuckets() {
    var data =
        StatusOverview.aggregate(
            "24h",
            now.minusSeconds(86400),
            now,
            List.of(
                sample(120, OPERATIONAL, 4), sample(60, OUTAGE, 700), sample(0, OPERATIONAL, 5)));
    assertThat(data.uptimePercent()).isEqualTo(66.67);
    assertThat(data.components().get(4).uptimePercent()).isNull();
    var db = data.components().get(0);
    assertThat(db.status()).isEqualTo(OPERATIONAL);
    assertThat(db.bars().get(47).status()).isEqualTo(OUTAGE);
    assertThat(db.bars().get(47).samples()).isEqualTo(3);
    assertThat(db.bars().subList(0, 47))
        .allMatch(bar -> bar.status() == NO_DATA && bar.samples() == 0);
    assertThat(data.latencySeries()).hasSize(3);
    assertThat(data.latencySummary().p95Ms()).isEqualTo(700);
    assertThat(data.latencySummary().p50Ms()).isEqualTo(5);
  }

  @Test
  void longHistoryLimitsChartWithoutChangingSummary() {
    List<Sample> samples = new ArrayList<>();
    for (int i = 120; i >= 0; i--) samples.add(sample(i * 60, OPERATIONAL, i));
    var data = StatusOverview.aggregate("7d", now.minusSeconds(604800), now, samples);
    assertThat(data.latencySeries()).hasSize(60);
    assertThat(data.latencySummary().p50Ms()).isEqualTo(60);
    assertThat(data.latencySummary().currentMs()).isZero();
    assertThat(data.latencySeries().get(59).at()).isEqualTo(now);
  }
}
