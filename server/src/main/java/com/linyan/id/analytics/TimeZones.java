package com.linyan.id.analytics;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.zone.ZoneRules;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
final class TimeZones {
  private final Set<String> databaseIds;
  private final Map<ZoneRules, String> equivalents = new HashMap<>();

  TimeZones(JdbcTemplate db) {
    // PostgreSQL installations may omit legacy IANA links that Java still accepts.
    var names =
        db.queryForList("select name from pg_catalog.pg_timezone_names order by name", String.class);
    databaseIds = Set.copyOf(names);
    var javaIds = ZoneId.getAvailableZoneIds();
    for (String name : names) {
      if (javaIds.contains(name)) equivalents.putIfAbsent(ZoneId.of(name).getRules(), name);
    }
  }

  ZoneId resolve(String raw) {
    if (raw == null || raw.isBlank() || raw.length() > 64) return ZoneOffset.UTC;
    try {
      var zone = ZoneId.of(raw.strip());
      // Resolve before calculating date bounds so SQL and Java always use the same zone.
      if (zone.normalized() instanceof ZoneOffset || equivalents.containsKey(zone.getRules()))
        return zone;
      return ZoneOffset.UTC;
    } catch (DateTimeException e) {
      return ZoneOffset.UTC;
    }
  }

  String sqlId(ZoneId zone) {
    // PostgreSQL's POSIX offset signs differ from Java's numeric ZoneOffset IDs.
    if (zone.normalized() instanceof ZoneOffset offset)
      return offset.getTotalSeconds() == 0
          ? "UTC"
          : "UTC" + ZoneOffset.ofTotalSeconds(-offset.getTotalSeconds()).getId();
    return databaseIds.contains(zone.getId()) ? zone.getId() : equivalents.get(zone.getRules());
  }

  static String id(ZoneId zone) {
    return zone.equals(ZoneOffset.UTC) ? "UTC" : zone.getId();
  }
}
