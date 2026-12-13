package com.linyan.id.analytics;

import com.linyan.id.common.ApiException;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class GrantUsageService {
  private final JdbcTemplate db;
  private final TimeZones timeZones;

  public GrantUsageService(JdbcTemplate db, TimeZones timeZones) {
    this.db = db;
    this.timeZones = timeZones;
  }

  public record AppUsage(
      String clientId,
      String clientName,
      String iconUrl,
      long total,
      long tokenIssued,
      long userInfoReads,
      Instant lastAccessedAt,
      boolean granted) {}

  public record DailyUsage(LocalDate date, long total, long tokenIssued, long userInfoReads) {}

  public record Summary(
      long totalAccesses,
      long tokenIssued,
      long userInfoReads,
      long activeDays,
      String topClientId,
      String topClientName,
      Instant lastAccessedAt) {}

  public record Overview(
      String range,
      String timezone,
      String selectedClientId,
      Summary summary,
      List<AppUsage> apps,
      List<DailyUsage> daily) {}

  public Overview usage(String userId, String range, String clientId, String tz) {
    int days =
        switch (range) {
          case "7d" -> 7;
          case "30d" -> 30;
          case "90d" -> 90;
          default -> throw new ApiException(400, "VALIDATION_ERROR");
        };
    var zone = timeZones.resolve(tz);
    var today = LocalDate.now(zone);
    var start = today.minusDays(days - 1);
    var from = Timestamp.from(start.atStartOfDay(zone).toInstant());
    var until = Timestamp.from(Instant.now());
    String selected = clientId == null ? "" : clientId.strip();
    var apps =
        db.query(
            """
            with usage as (
              select client_id, count(*) total,
                count(*) filter(where event_type='TOKEN_ISSUED') token_issued,
                count(*) filter(where event_type='USERINFO') userinfo_reads,
                max(created_at) last_accessed_at
              from app_access_event where user_id=? and created_at>=? and created_at<=?
              group by client_id
            ), grants as (
              select c.client_id from oauth2_authorization_consent g
              join oauth2_registered_client c on c.id=g.registered_client_id
              where g.principal_name=?
            )
            select coalesce(u.client_id,g.client_id) client_id,
              coalesce(c.client_name,u.client_id,g.client_id) client_name,
              m.icon_updated_at, coalesce(u.total,0) total,
              coalesce(u.token_issued,0) token_issued, coalesce(u.userinfo_reads,0) userinfo_reads,
              u.last_accessed_at, g.client_id is not null granted
            from usage u full join grants g on u.client_id=g.client_id
            left join oauth2_registered_client c on c.client_id=coalesce(u.client_id,g.client_id)
            left join client_metadata m on m.client_id=c.client_id
            order by total desc, client_name asc, coalesce(u.client_id,g.client_id) asc
            """,
            (rs, row) -> {
              String id = rs.getString("client_id");
              var icon = rs.getTimestamp("icon_updated_at");
              var last = rs.getTimestamp("last_accessed_at");
              return new AppUsage(
                  id,
                  rs.getString("client_name"),
                  icon == null ? "" : "/api/v1/apps/" + id + "/icon?v=" + icon.getTime(),
                  rs.getLong("total"),
                  rs.getLong("token_issued"),
                  rs.getLong("userinfo_reads"),
                  last == null ? null : last.toInstant(),
                  rs.getBoolean("granted"));
            },
            userId,
            from,
            until,
            userId);
    Map<LocalDate, DailyUsage> buckets = new HashMap<>();
    db.query(
        """
        select date(created_at at time zone ?) as bucket_date, count(*) total,
          count(*) filter(where event_type='TOKEN_ISSUED') token_issued,
          count(*) filter(where event_type='USERINFO') userinfo_reads
        from app_access_event where user_id=? and created_at>=? and created_at<=?
          and (?='' or client_id=?) group by bucket_date
        """,
        (org.springframework.jdbc.core.RowCallbackHandler)
            rs -> {
              var date = rs.getDate("bucket_date").toLocalDate();
              buckets.put(
                  date,
                  new DailyUsage(
                      date,
                      rs.getLong("total"),
                      rs.getLong("token_issued"),
                      rs.getLong("userinfo_reads")));
            },
        timeZones.sqlId(zone),
        userId,
        from,
        until,
        selected,
        selected);
    var daily =
        start
            .datesUntil(today.plusDays(1))
            .map(day -> buckets.getOrDefault(day, new DailyUsage(day, 0, 0, 0)))
            .toList();
    var filtered =
        apps.stream().filter(app -> selected.isEmpty() || app.clientId().equals(selected)).toList();
    var top = filtered.stream().filter(app -> app.total() > 0).findFirst().orElse(null);
    var summary =
        new Summary(
            filtered.stream().mapToLong(AppUsage::total).sum(),
            filtered.stream().mapToLong(AppUsage::tokenIssued).sum(),
            filtered.stream().mapToLong(AppUsage::userInfoReads).sum(),
            daily.stream().filter(day -> day.total() > 0).count(),
            top == null ? "" : top.clientId(),
            top == null ? "" : top.clientName(),
            filtered.stream()
                .map(AppUsage::lastAccessedAt)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(null));
    return new Overview(range, TimeZones.id(zone), selected, summary, apps, daily);
  }
}
