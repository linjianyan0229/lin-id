package com.linyan.id;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.linyan.id.account.Accounts;
import com.linyan.id.analytics.AdminAnalyticsService;
import com.linyan.id.analytics.AppAccessRecorder;
import com.linyan.id.applications.Clients;
import com.linyan.id.notification.MailService;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:postgresql://127.0.0.1:5432/linyan_test",
      "id.key-path=../.local/test-signing.jwk",
      "id.status.probe-interval-ms=3600000"
    })
@AutoConfigureMockMvc
class AnalyticsChartsTest {
  @Autowired Accounts accounts;
  @Autowired Clients clients;
  @Autowired JdbcTemplate db;
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @Autowired AppAccessRecorder recorder;
  @Autowired AdminAnalyticsService analytics;
  @MockitoBean MailService mail;
  String uid, other, clientId;
  static final String USAGE = "/api/v1/account/grants/usage";
  static final String HEATMAP = "/api/v1/admin/analytics/user-heatmap";
  static final String PASSWORD = "analytics-integration-password";
  static final String CALLBACK = "http://127.0.0.1:3999/callback";

  @BeforeEach
  void setup() {
    uid = register();
    other = register();
    clientId = "analytics-" + UUID.randomUUID();
    clients.upsert(
        uid,
        clientId,
        "Analytics app",
        "PUBLIC",
        List.of(CALLBACK),
        Set.of("openid", "profile", "email"),
        true);
    db.update("update identity_email set verified=true where user_id in (?,?)", uid, other);
  }

  String register() {
    return (String)
        accounts
            .register(UUID.randomUUID() + "@example.test", PASSWORD, "Analytics test", "en-US")
            .get("id");
  }

  @AfterEach
  void cleanup() {
    db.update("delete from oauth2_authorization where principal_name in (?,?)", uid, other);
    db.update("delete from oauth2_authorization_consent where principal_name in (?,?)", uid, other);
    db.update("delete from client_metadata where client_id=?", clientId);
    db.update("delete from client_status where client_id=?", clientId);
    db.update("delete from oauth2_registered_client where client_id=?", clientId);
    db.update("delete from verification_token where user_id in (?,?)", uid, other);
    db.update("delete from password_credential where user_id in (?,?)", uid, other);
    db.update("delete from identity_email where user_id in (?,?)", uid, other);
    db.update("delete from audit_event where actor in (?,?)", uid, other);
    db.update("delete from id_user where id in (?,?)", uid, other);
  }

  String query(String url, String key) {
    return URLDecoder.decode(
        UriComponentsBuilder.fromUriString(url).build().getQueryParams().getFirst(key),
        StandardCharsets.UTF_8);
  }

  JsonNode exchange() throws Exception {
    String verifier = "analytics-proof-key-" + UUID.randomUUID();
    String challenge =
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(
                MessageDigest.getInstance("SHA-256")
                    .digest(verifier.getBytes(StandardCharsets.US_ASCII)));
    var authorization =
        mvc.perform(
                get("/oauth2/authorize")
                    .with(user(uid))
                    .queryParam("response_type", "code")
                    .queryParam("client_id", clientId)
                    .queryParam("redirect_uri", CALLBACK)
                    .queryParam("scope", "openid profile email")
                    .queryParam("state", UUID.randomUUID().toString())
                    .queryParam("nonce", UUID.randomUUID().toString())
                    .queryParam("code_challenge", challenge)
                    .queryParam("code_challenge_method", "S256")
                    .queryParam("prompt", "consent"))
            .andExpect(status().is3xxRedirection())
            .andReturn()
            .getResponse()
            .getRedirectedUrl();
    assertThat(authorization).contains("/consent");
    var callback =
        mvc.perform(
                post("/oauth2/authorize")
                    .with(user(uid))
                    .with(csrf())
                    .contentType("application/x-www-form-urlencoded")
                    .param("client_id", clientId)
                    .param("state", query(authorization, "state"))
                    .param("scope", "profile", "email"))
            .andExpect(status().is3xxRedirection())
            .andReturn()
            .getResponse()
            .getRedirectedUrl();
    assertThat(callback).startsWith(CALLBACK).contains("code=");
    return json.readTree(
        mvc.perform(
                post("/oauth2/token")
                    .contentType("application/x-www-form-urlencoded")
                    .param("grant_type", "authorization_code")
                    .param("client_id", clientId)
                    .param("redirect_uri", CALLBACK)
                    .param("code", query(callback, "code"))
                    .param("code_verifier", verifier))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id_token").isString())
            .andReturn()
            .getResponse()
            .getContentAsString());
  }

  @Test
  void oidcRecordsOneAccessTokenAndOneUserinfoAndPreservesGrantFields() throws Exception {
    var tokens = exchange();
    mvc.perform(
            get("/userinfo")
                .header("Authorization", "Bearer " + tokens.get("access_token").asText()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.sub").value(uid));
    assertThat(
            db.queryForList(
                "select event_type from app_access_event where user_id=?", String.class, uid))
        .containsExactlyInAnyOrder("TOKEN_ISSUED", "USERINFO");
    var usage = usage("7d", "Asia/Shanghai", "", uid);
    assertThat(usage.get("daily").size()).isEqualTo(7);
    assertThat(usage.at("/summary/totalAccesses").asLong()).isEqualTo(2);
    assertThat(usage.at("/summary/tokenIssued").asLong()).isEqualTo(1);
    assertThat(usage.at("/summary/userInfoReads").asLong()).isEqualTo(1);
    assertThat(usage.at("/summary/activeDays").asLong()).isEqualTo(1);
    assertThat(usage("7d", "UTC", clientId, uid).at("/summary/totalAccesses").asLong())
        .isEqualTo(2);
    assertThat(usage("7d", "UTC", "unrelated-app", uid).at("/summary/totalAccesses").asLong())
        .isZero();
    assertThat(usage("7d", "UTC", clientId, other).at("/summary/totalAccesses").asLong()).isZero();
    mvc.perform(get("/api/v1/account/grants").with(user(uid)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].client_id").value(clientId))
        .andExpect(jsonPath("$[0].client_name").value("Analytics app"))
        .andExpect(jsonPath("$[0].authorities").isString())
        .andExpect(jsonPath("$[0].granted_at").exists())
        .andExpect(jsonPath("$[0].access_count_30d").value(2))
        .andExpect(jsonPath("$[0].last_accessed_at").exists());
    mvc.perform(delete("/api/v1/account/grants/" + clientId).with(user(uid)).with(csrf()))
        .andExpect(status().isNoContent());
    var revoked = usage("7d", "UTC", "", uid);
    assertThat(revoked.at("/apps/0/granted").asBoolean()).isFalse();
    assertThat(revoked.at("/summary/totalAccesses").asLong()).isEqualTo(2);
  }

  JsonNode usage(String range, String zone, String client, String userId) throws Exception {
    return json.readTree(
        mvc.perform(
                get(USAGE)
                    .with(user(userId))
                    .param("range", range)
                    .param("tz", zone)
                    .param("clientId", client))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString());
  }

  void event(String userId, String app, String type, Instant at) {
    db.update(
        "insert into app_access_event(user_id,client_id,event_type,created_at) values(?,?,?,?)",
        userId,
        app,
        type,
        Timestamp.from(at));
  }

  @Test
  @Transactional
  void usageFillsDaysAndKeepsZeroGrantsAndDeletedAppHistoryWithTimezoneBoundaries()
      throws Exception {
    db.update(
        "insert into oauth2_authorization_consent(registered_client_id,principal_name,authorities)"
            + " values(?,?,?)",
        clients.raw(clientId).getId(),
        uid,
        "SCOPE_openid");
    db.update(
        "insert into client_metadata(client_id,icon_updated_at) values(?,?)",
        clientId,
        Timestamp.from(Instant.parse("2020-01-01T00:00:00Z")));
    var zone = ZoneId.of("Asia/Shanghai");
    var today = LocalDate.now(zone);
    var midnight = today.atStartOfDay(zone).toInstant();
    event(uid, "deleted-app", "TOKEN_ISSUED", midnight.minusSeconds(1));
    event(uid, "deleted-app", "USERINFO", midnight);
    event(other, clientId, "USERINFO", midnight);
    for (int days : List.of(7, 30, 90)) {
      var result = usage(days + "d", zone.getId(), "", uid);
      assertThat(result.get("daily").size()).isEqualTo(days);
      for (int index = 0; index < days; index++) {
        var bucket = result.get("daily").get(index);
        assertThat(bucket.get("date").asText())
            .isEqualTo(today.minusDays(days - 1 - index).toString());
        assertThat(bucket.get("total").asLong()).isEqualTo(index >= days - 2 ? 1 : 0);
      }
      assertThat(result.at("/apps/0/clientId").asText()).isEqualTo("deleted-app");
      assertThat(result.at("/apps/0/granted").asBoolean()).isFalse();
      assertThat(result.at("/apps/1/granted").asBoolean()).isTrue();
      assertThat(result.at("/apps/1/total").asLong()).isZero();
      assertThat(result.at("/apps/1/iconUrl").asText())
          .startsWith("/api/v1/apps/" + clientId + "/icon?v=");
    }
    var filtered = usage("7d", zone.getId(), clientId, uid);
    assertThat(filtered.get("apps").size()).isEqualTo(2);
    assertThat(filtered.at("/summary/totalAccesses").asLong()).isZero();
    assertThat(filtered.at("/summary/lastAccessedAt").isNull()).isTrue();
    for (String invalid : List.of("", "Invalid/Zone", "x".repeat(65)))
      assertThat(usage("7d", invalid, "", uid).get("timezone").asText()).isEqualTo("UTC");
    assertThat(usage("7d", "+08:00", "", uid).get("daily"))
        .isEqualTo(usage("7d", "Asia/Shanghai", "", uid).get("daily"));
    mvc.perform(get(USAGE).with(user(uid)).param("range", "1y"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
  }

  @Test
  @Transactional
  void administratorMetricsCountDistinctUsersAndEventsAcrossBothViews() throws Exception {
    db.update("delete from app_access_event");
    db.update("delete from audit_event");
    db.update("update id_user set created_at='2000-01-01T00:00:00Z'");
    var zone = ZoneId.of("Asia/Shanghai");
    var today = LocalDate.now(zone);
    var at = today.atStartOfDay(zone).toInstant();
    db.update("update id_user set created_at=? where id in (?,?)", Timestamp.from(at), uid, other);
    db.update(
        "insert into audit_event(actor,action,result,created_at) values(?,'LOGIN','SUCCESS',?)",
        uid,
        Timestamp.from(at));
    db.update(
        "insert into audit_event(actor,action,result,created_at) values(?,'LOGIN','FAILURE',?)",
        other,
        Timestamp.from(at));
    db.update(
        "insert into audit_event(action,result,created_at) values('LOGIN','SUCCESS',?)",
        Timestamp.from(at));
    event(uid, clientId, "TOKEN_ISSUED", at);
    event(other, clientId, "USERINFO", at);
    event(uid, clientId, "TOKEN_ISSUED", at.minusSeconds(86400 * 7));
    for (String metric : List.of("active", "new", "logins")) {
      long expectedToday = metric.equals("logins") ? 3 : 2;
      for (int weeks : List.of(12, 26, 52)) {
        var result = heatmap("calendar", metric, weeks + "w", true);
        var start =
            today.minusWeeks(weeks - 1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        assertThat(result.get("calendar").size())
            .isEqualTo((int) start.datesUntil(today.plusDays(1)).count());
        assertThat(result.at("/calendar/0/date").asText()).isEqualTo(start.toString());
        assertThat(result.at("/calendar/0/weekday").asInt()).isEqualTo(1);
        assertThat(result.get("weekly").isEmpty()).isTrue();
        assertThat(result.at("/summary/todayValue").asLong()).isEqualTo(expectedToday);
        assertThat(result.at("/summary/activeUsers30d").asLong()).isEqualTo(2);
        assertThat(result.at("/summary/periodTotal").asLong())
            .isEqualTo(expectedToday + (metric.equals("new") ? 0 : 1));
        assertThat(result.at("/summary/peakValue").asLong()).isEqualTo(expectedToday);
        assertThat(result.at("/summary/totalUsers").asLong())
            .isEqualTo(db.queryForObject("select count(*) from id_user", Long.class));
        assertThat(result.at("/summary/verifiedUsers").asLong())
            .isEqualTo(
                db.queryForObject(
                    "select count(*) from identity_email where verified", Long.class));
        assertCells(result.get("calendar"));
      }
      for (String range : List.of("30d", "90d")) {
        var result = heatmap("weekly", metric, range, true);
        assertThat(result.get("weekly").size()).isEqualTo(168);
        assertThat(result.get("calendar").isEmpty()).isTrue();
        assertThat(result.at("/summary/periodTotal").asLong())
            .isEqualTo(metric.equals("logins") ? 4 : 2);
        assertThat(result.at("/weekly/0/weekday").asInt()).isEqualTo(1);
        assertThat(result.at("/weekly/167/weekday").asInt()).isEqualTo(7);
        assertThat(result.at("/weekly/167/hour").asInt()).isEqualTo(23);
        assertCells(result.get("weekly"));
      }
    }
    var cached = heatmap("calendar", "logins", "12w", true);
    event(uid, clientId, "USERINFO", at);
    assertThat(heatmap("calendar", "logins", "12w", false)).isEqualTo(cached);
    assertThat(heatmap("calendar", "logins", "12w", true).at("/summary/todayValue").asLong())
        .isEqualTo(4);
    db.update("delete from app_access_event");
    db.update("delete from audit_event");
    var empty = heatmap("weekly", "active", "30d", true);
    empty.get("weekly").forEach(cell -> assertThat(cell.get("level").asInt()).isZero());
  }

  JsonNode heatmap(String mode, String metric, String range, boolean refresh) throws Exception {
    var body =
        mvc.perform(
                get(HEATMAP)
                    .with(user(uid).roles("ADMIN"))
                    .param("mode", mode)
                    .param("metric", metric)
                    .param("range", range)
                    .param("tz", "Asia/Shanghai")
                    .param("refresh", String.valueOf(refresh)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(body)
        .doesNotContain(
            uid, other, "@example.test", PASSWORD, "password", "email", "nickname", "user_id");
    return json.readTree(body);
  }

  void assertCells(JsonNode cells) {
    cells.forEach(
        cell -> {
          long value = cell.get("value").asLong();
          assertThat(cell.get("level").asInt()).isBetween(0, 4);
          assertThat(cell.get("level").asInt() == 0).isEqualTo(value == 0);
        });
  }

  @Test
  void analyticsEnforcesPermissionsValidationAndTimezoneFallback() throws Exception {
    mvc.perform(get(HEATMAP)).andExpect(status().isUnauthorized());
    mvc.perform(get(USAGE)).andExpect(status().isUnauthorized());
    mvc.perform(get(HEATMAP).with(user(uid))).andExpect(status().isForbidden());
    for (var parameter :
        List.of(Map.entry("mode", "bad"), Map.entry("metric", "bad"), Map.entry("range", "30d"))) {
      mvc.perform(
              get(HEATMAP)
                  .with(user(uid).roles("ADMIN"))
                  .param(parameter.getKey(), parameter.getValue()))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }
    mvc.perform(
            get(HEATMAP)
                .with(user(uid).roles("ADMIN"))
                .param("mode", "weekly")
                .param("range", "52w"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    mvc.perform(
            get(HEATMAP)
                .with(user(uid).roles("ADMIN"))
                .param("mode", "weekly")
                .param("tz", "invalid"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.timezone").value("UTC"))
        .andExpect(jsonPath("$.range").value("30d"));
  }

  @Test
  void recorderRejectsInvalidInputAndContainsDatabaseFailures() {
    assertThatCode(
            () -> {
              recorder.record(null, clientId, "USERINFO");
              recorder.record(uid, " ", "USERINFO");
              recorder.record(uid, clientId, "INVALID");
              recorder.record("missing-user", clientId, "TOKEN_ISSUED");
            })
        .doesNotThrowAnyException();
    assertThat(
            db.queryForObject(
                "select count(*) from app_access_event where user_id=?", Long.class, uid))
        .isZero();
    recorder.record(uid, clientId, "USERINFO");
    assertThat(
            db.queryForObject(
                "select count(*) from app_access_event where user_id=?", Long.class, uid))
        .isEqualTo(1);
  }

  @Test
  @Transactional
  void quantileLevelsAndCacheCapacityRemainBounded() throws Exception {
    db.update("delete from app_access_event");
    db.update("delete from audit_event");
    var today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
    for (int day = 1; day <= 8; day++) {
      for (int count = 0; count < day * 5; count++)
        event(
            uid,
            clientId,
            "TOKEN_ISSUED",
            today.minusDays(day).atStartOfDay(ZoneId.of("Asia/Shanghai")).toInstant());
    }
    var result = heatmap("calendar", "logins", "12w", true);
    assertThat(result.get("thresholds").size()).isEqualTo(4);
    assertCells(result.get("calendar"));
    var first = analytics.userHeatmap("weekly", "new", "30d", "UTC", true);
    for (String zone : ZoneId.getAvailableZoneIds().stream().sorted().limit(65).toList())
      analytics.userHeatmap("weekly", "new", "30d", zone, true);
    assertThat(analytics.userHeatmap("weekly", "new", "30d", "UTC", false)).isNotSameAs(first);
  }
}
