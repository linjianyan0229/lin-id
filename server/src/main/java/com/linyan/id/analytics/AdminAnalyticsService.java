package com.linyan.id.analytics;

import com.linyan.id.common.ApiException;
import java.sql.Timestamp;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class AdminAnalyticsService {
  private static final String ACTIVITY =
      """
      select actor user_id, created_at ts from audit_event
        where action='LOGIN' and result='SUCCESS' and actor is not null
      union all select user_id, created_at ts from app_access_event
      """;
  private final JdbcTemplate db;
  private final TimeZones timeZones;
  private final Map<String, CachedHeatmap> cache = new LinkedHashMap<>();

  public AdminAnalyticsService(JdbcTemplate db, TimeZones timeZones) {
    this.db = db;
    this.timeZones = timeZones;
  }

  public record CalendarCell(LocalDate date, int weekday, long value, int level) {}

  public record WeeklyCell(int weekday, int hour, long value, int level) {}

  public record Summary(
      long totalUsers,
      long verifiedUsers,
      long todayValue,
      long activeUsers30d,
      long periodTotal,
      long peakValue,
      String peakLabel) {}

  public record Overview(
      String mode,
      String metric,
      String range,
      String timezone,
      Instant generatedAt,
      Summary summary,
      List<Long> thresholds,
      List<CalendarCell> calendar,
      List<WeeklyCell> weekly) {}

  private record CachedHeatmap(Instant expiresAt, Overview overview) {}

  public synchronized Overview userHeatmap(
      String mode, String metric, String range, String tz, boolean refresh) {
    if (!Set.of("calendar", "weekly").contains(mode)
        || !Set.of("active", "new", "logins").contains(metric))
      throw new ApiException(400, "VALIDATION_ERROR");
    var ranges = mode.equals("calendar") ? Set.of("12w", "26w", "52w") : Set.of("30d", "90d");
    if (!ranges.contains(range)) throw new ApiException(400, "VALIDATION_ERROR");
    var zone = timeZones.resolve(tz);
    var today = LocalDate.now(zone);
    var now = Instant.now();
    String key = String.join("|", mode, metric, range, TimeZones.id(zone), today.toString());
    cache.entrySet().removeIf(entry -> !entry.getValue().expiresAt().isAfter(now));
    var cached = cache.get(key);
    if (!refresh && cached != null) return cached.overview();

    int length = Integer.parseInt(range.substring(0, range.length() - 1));
    var start =
        mode.equals("calendar")
            ? today.minusWeeks(length - 1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            : today.minusDays(length - 1);
    var from = Timestamp.from(start.atStartOfDay(zone).toInstant());
    var until = Timestamp.from(now);
    String source =
        metric.equals("new") ? "select id user_id, created_at ts from id_user" : ACTIVITY;
    String count = metric.equals("active") ? "count(distinct user_id)" : "count(*)";
    String sqlZone = timeZones.sqlId(zone);
    Map<LocalDate, Long> dates = new HashMap<>();
    Map<Integer, Long> hours = new HashMap<>();
    if (mode.equals("calendar")) {
      db.query(
          "select date(ts at time zone ?) as bucket_date,"
              + count
              + " value from ("
              + source
              + ") events where ts>=? and ts<=? group by bucket_date",
          (org.springframework.jdbc.core.RowCallbackHandler)
              rs -> dates.put(rs.getDate("bucket_date").toLocalDate(), rs.getLong("value")),
          sqlZone,
          from,
          until);
    } else {
      db.query(
          "select extract(isodow from ts at time zone ?)::int weekday,"
              + " extract(hour from ts at time zone ?)::int as bucket_hour,"
              + count
              + " value from ("
              + source
              + ") events where ts>=? and ts<=? group by weekday,bucket_hour",
          (org.springframework.jdbc.core.RowCallbackHandler)
              rs ->
                  hours.put(
                      (rs.getInt("weekday") - 1) * 24 + rs.getInt("bucket_hour"),
                      rs.getLong("value")),
          sqlZone,
          sqlZone,
          from,
          until);
    }
    var values = mode.equals("calendar") ? dates.values() : hours.values();
    var thresholds = thresholds(values);
    var calendar = new ArrayList<CalendarCell>();
    var weekly = new ArrayList<WeeklyCell>();
    if (mode.equals("calendar")) {
      start
          .datesUntil(today.plusDays(1))
          .forEach(
              day -> {
                long value = dates.getOrDefault(day, 0L);
                calendar.add(
                    new CalendarCell(
                        day, day.getDayOfWeek().getValue(), value, level(value, thresholds)));
              });
    } else {
      for (int weekday = 1; weekday <= 7; weekday++) {
        for (int hour = 0; hour < 24; hour++) {
          long value = hours.getOrDefault((weekday - 1) * 24 + hour, 0L);
          weekly.add(new WeeklyCell(weekday, hour, value, level(value, thresholds)));
        }
      }
    }
    var users =
        db.queryForMap(
            """
            select count(*) total, count(*) filter(where e.verified) verified
            from id_user u left join identity_email e on e.user_id=u.id
            """);
    long active30d =
        db.queryForObject(
            "select count(distinct user_id) from (" + ACTIVITY + ") events where ts>=? and ts<=?",
            Long.class,
            Timestamp.from(today.minusDays(29).atStartOfDay(zone).toInstant()),
            until);
    long todayValue =
        db.queryForObject(
            "select " + count + " from (" + source + ") events where ts>=? and ts<=?",
            Long.class,
            Timestamp.from(today.atStartOfDay(zone).toInstant()),
            until);
    long peakValue = values.stream().mapToLong(Long::longValue).max().orElse(0);
    String peakLabel = "";
    if (peakValue > 0) {
      peakLabel =
          mode.equals("calendar")
              ? calendar.stream()
                  .filter(cell -> cell.value() == peakValue)
                  .findFirst()
                  .orElseThrow()
                  .date()
                  .toString()
              : weekly.stream()
                  .filter(cell -> cell.value() == peakValue)
                  .findFirst()
                  .map(
                      cell ->
                          cell.weekday() + " " + String.format(Locale.ROOT, "%02d:00", cell.hour()))
                  .orElse("");
    }
    var summary =
        new Summary(
            ((Number) users.get("total")).longValue(),
            ((Number) users.get("verified")).longValue(),
            todayValue,
            active30d,
            values.stream().mapToLong(Long::longValue).sum(),
            peakValue,
            peakLabel);
    var overview =
        new Overview(
            mode,
            metric,
            range,
            TimeZones.id(zone),
            Instant.now(),
            summary,
            thresholds,
            List.copyOf(calendar),
            List.copyOf(weekly));
    cache.remove(key);
    if (cache.size() >= 64) cache.remove(cache.keySet().iterator().next());
    cache.put(key, new CachedHeatmap(Instant.now().plusSeconds(30), overview));
    return overview;
  }

  private static List<Long> thresholds(Collection<Long> values) {
    var positive = values.stream().filter(value -> value > 0).sorted().toList();
    if (positive.isEmpty() || positive.get(positive.size() - 1) <= 4)
      return List.of(1L, 2L, 3L, 4L);
    int last = positive.size() - 1;
    return List.of(1L, positive.get(last / 4), positive.get(last / 2), positive.get(last * 3 / 4));
  }

  private static int level(long value, List<Long> thresholds) {
    if (value == 0) return 0;
    int level = 1;
    for (int index = 1; index < thresholds.size(); index++) {
      if (value >= thresholds.get(index)) level = index + 1;
    }
    return level;
  }
}
