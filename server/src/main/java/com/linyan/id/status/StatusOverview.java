package com.linyan.id.status;

import java.time.*;
import java.util.*;
import java.util.function.Function;

public record StatusOverview(
    State overallStatus,
    Instant checkedAt,
    String range,
    Double uptimePercent,
    List<Component> components,
    List<Point> latencySeries,
    Summary latencySummary) {
  // Declaration order defines the worst state in a bucket.
  enum State {
    NO_DATA,
    NOT_CONFIGURED,
    OPERATIONAL,
    DEGRADED,
    OUTAGE
  }

  record Sample(Instant at, State overall, int latency, List<State> states) {}

  record Component(
      String key, State status, Integer latencyMs, Double uptimePercent, List<Bar> bars) {}

  record Bar(Instant start, Instant end, State status, Integer avgLatencyMs, int samples) {}

  record Point(Instant at, int ms) {}

  record Summary(Integer currentMs, Integer p50Ms, Integer p95Ms) {}

  private static final List<String> KEYS =
      List.of("database", "authentication", "oidc", "mail", "turnstile");

  private static Double uptime(List<Sample> samples, Function<Sample, State> state) {
    int total = 0, good = 0;
    for (var sample : samples) {
      State value = state.apply(sample);
      if (value == State.NO_DATA || value == State.NOT_CONFIGURED) continue;
      total++;
      if (value == State.OPERATIONAL) good++;
    }
    return total == 0 ? null : Math.round(good * 10000.0 / total) / 100.0;
  }

  static StatusOverview aggregate(String range, Instant from, Instant now, List<Sample> samples) {
    int count = range.equals("24h") ? 48 : 28;
    Duration step = Duration.between(from, now).dividedBy(count);
    Sample last = samples.isEmpty() ? null : samples.get(samples.size() - 1);
    List<Component> components = new ArrayList<>();
    for (int i = 0; i < KEYS.size(); i++) {
      final int index = i;
      List<Bar> bars = new ArrayList<>();
      int cursor = 0;
      Instant start = from;
      for (int b = 0; b < count; b++) {
        Instant end = start.plus(step);
        int first = cursor;
        long sum = 0;
        State worst = State.NO_DATA;
        while (cursor < samples.size() && !samples.get(cursor).at.isAfter(end)) {
          var sample = samples.get(cursor++);
          var state = sample.states.get(i);
          if (state.compareTo(worst) > 0) worst = state;
          sum += sample.latency;
        }
        int n = cursor - first;
        bars.add(
            new Bar(
                start, end, worst, i == 0 && n > 0 ? (int) Math.round((double) sum / n) : null, n));
        start = end;
      }
      State current = last == null ? State.NO_DATA : last.states.get(i);
      components.add(
          new Component(
              KEYS.get(i),
              current,
              i == 0 && last != null ? last.latency : null,
              current == State.NOT_CONFIGURED ? null : uptime(samples, s -> s.states.get(index)),
              bars));
    }
    // Downsample by time, never synthesize points for empty intervals.
    var points = new TreeMap<Long, Point>();
    if (last != null) {
      Instant first = samples.get(0).at;
      long span = Math.max(1, Duration.between(first, last.at).toNanos());
      for (var s : samples) {
        long slot = Math.min(59, Duration.between(first, s.at).toNanos() * 60 / span);
        points.put(slot, new Point(s.at, s.latency));
      }
    }
    int[] ms = samples.stream().mapToInt(Sample::latency).sorted().toArray();
    var summary =
        last == null
            ? new Summary(null, null, null)
            : new Summary(
                last.latency, ms[(ms.length - 1) / 2], ms[(int) Math.ceil(ms.length * .95) - 1]);
    return new StatusOverview(
        last == null ? State.NO_DATA : last.overall,
        last == null ? null : last.at,
        range,
        uptime(samples, Sample::overall),
        components,
        List.copyOf(points.values()),
        summary);
  }
}
