package com.linyan.id.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class TimeZonesTest {
  @Test
  void legacyNamesKeepTheirRulesWhenPostgresOmitsAliases() {
    var db = mock(JdbcTemplate.class);
    when(db.queryForList(anyString(), eq(String.class)))
        .thenReturn(List.of("Africa/Asmara", "America/New_York", "UTC"));
    var zones = new TimeZones(db);
    var asmera = zones.resolve("Africa/Asmera");
    assertThat(TimeZones.id(asmera)).isEqualTo("Africa/Asmera");
    assertThat(zones.sqlId(asmera)).isEqualTo("Africa/Asmara");
    assertThat(zones.sqlId(zones.resolve("US/Eastern"))).isEqualTo("America/New_York");
    assertThat(zones.sqlId(zones.resolve("+05:30"))).isEqualTo("UTC-05:30");
    assertThat(zones.resolve("Europe/Paris")).isEqualTo(ZoneOffset.UTC);
  }
}
