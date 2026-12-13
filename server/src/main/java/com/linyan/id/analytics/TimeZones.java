package com.linyan.id.analytics;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.time.ZoneOffset;

final class TimeZones {
  private TimeZones() {}

  static ZoneId resolve(String raw) {
    if (raw == null || raw.isBlank() || raw.length() > 64) return ZoneOffset.UTC;
    try {
      return ZoneId.of(raw.strip());
    } catch (DateTimeException e) {
      return ZoneOffset.UTC;
    }
  }

  static String sqlId(ZoneId zone) {
    // PostgreSQL's POSIX offset signs differ from Java's numeric ZoneOffset IDs.
    return zone.normalized() instanceof ZoneOffset offset
        ? (offset.getTotalSeconds() == 0
            ? "UTC"
            : "UTC" + ZoneOffset.ofTotalSeconds(-offset.getTotalSeconds()).getId())
        : zone.getId();
  }

  static String id(ZoneId zone) {
    return zone.equals(ZoneOffset.UTC) ? "UTC" : zone.getId();
  }
}
