package com.linyan.id.status;

import static com.linyan.id.status.StatusOverview.State.*;

import com.linyan.id.authentication.SigningKeys;
import com.linyan.id.common.ApiException;
import com.linyan.id.settings.SystemSettingsService;
import com.linyan.id.status.StatusOverview.Sample;
import com.linyan.id.status.StatusOverview.State;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class ServiceStatusService {
  private final JdbcTemplate db;
  private final SigningKeys.Ring ring;
  private final SystemSettingsService settings;
  private final String mailHost;
  private final int mailPort;
  private final Map<String, Snapshot> cache = new HashMap<>();
  private final Deque<Sample> pending = new ArrayDeque<>();

  private record Snapshot(Instant expires, StatusOverview data) {}

  public ServiceStatusService(
      JdbcTemplate db,
      SigningKeys.Ring ring,
      SystemSettingsService settings,
      @Value("${spring.mail.host}") String mailHost,
      @Value("${spring.mail.port}") int mailPort) {
    this.db = db;
    this.ring = ring;
    this.settings = settings;
    this.mailHost = mailHost;
    this.mailPort = mailPort;
  }

  private State check(Supplier<State> check, State failure) {
    try {
      return check.get();
    } catch (RuntimeException e) {
      return failure;
    }
  }

  private State mail() {
    var mail = settings.mail();
    var address =
        new InetSocketAddress(
            mail.enabled() ? mail.host() : mailHost, mail.enabled() ? mail.port() : mailPort);
    try (var socket = new Socket()) {
      socket.connect(address, 2000);
    } catch (IOException e) {
      return DEGRADED;
    }
    var latest =
        db.queryForList(
            """
            select action from audit_event where created_at >= now()-interval '15 minutes'
              and action in ('MAIL_SENT','MAIL_FAILED') order by id desc limit 2
            """,
            String.class);
    return latest.equals(List.of("MAIL_FAILED", "MAIL_FAILED")) ? DEGRADED : OPERATIONAL;
  }

  private State turnstile() {
    if (!settings.turnstile().enabled()) return NOT_CONFIGURED;
    return db.queryForObject(
            """
            select exists(select 1 from audit_event where action='CAPTCHA_UNAVAILABLE'
              and created_at >= now()-interval '15 minutes')
            """,
            Boolean.class)
        ? DEGRADED
        : OPERATIONAL;
  }

  @EventListener(ApplicationReadyEvent.class)
  @Scheduled(
      initialDelayString = "${id.status.probe-interval-ms:60000}",
      fixedDelayString = "${id.status.probe-interval-ms:60000}")
  public void scheduledProbe() {
    try {
      probeAndRecord();
    } catch (RuntimeException e) {
      LoggerFactory.getLogger(getClass())
          .warn("Status sampling failed: {}", e.getClass().getSimpleName());
    }
  }

  public synchronized void probeAndRecord() {
    long start = System.nanoTime();
    State database =
        check(
            () -> db.queryForObject("select 1", Integer.class) == 1 ? OPERATIONAL : OUTAGE, OUTAGE);
    int latency = (int) Math.round((System.nanoTime() - start) / 1_000_000.0);
    if (database == OPERATIONAL && latency >= 500) database = DEGRADED;
    State auth =
        database == OUTAGE
            ? OUTAGE
            : check(
                () -> {
                  db.queryForObject(
                      "select exists(select 1 from spring_session where expiry_time>0)",
                      Boolean.class);
                  return OPERATIONAL;
                },
                OUTAGE);
    State oidc =
        database == OUTAGE
            ? OUTAGE
            : check(
                () -> {
                  db.queryForObject(
                      "select exists(select 1 from oauth2_registered_client)", Boolean.class);
                  return ring.active() != null && !ring.published().getKeys().isEmpty()
                      ? OPERATIONAL
                      : OUTAGE;
                },
                OUTAGE);
    State mail = database == OUTAGE ? NO_DATA : check(this::mail, DEGRADED);
    State captcha = database == OUTAGE ? NO_DATA : check(this::turnstile, DEGRADED);
    State overall = Collections.max(List.of(database, auth, oidc, mail, captcha));
    // Queue failed writes so a database outage is still counted after recovery.
    if (pending.size() >= 43200) pending.removeFirst();
    pending.addLast(
        new Sample(Instant.now(), overall, latency, List.of(database, auth, oidc, mail, captcha)));
    cache.clear();
    if (database == OUTAGE) return;
    while (!pending.isEmpty()) {
      Sample s = pending.getFirst();
      var states = s.states();
      db.update(
          """
          insert into service_status_sample(sampled_at,overall_status,db_latency_ms,db_status,
            auth_status,oidc_status,mail_status,turnstile_status) values(?,?,?,?,?,?,?,?)
          """,
          Timestamp.from(s.at()),
          s.overall().name(),
          s.latency(),
          states.get(0).name(),
          states.get(1).name(),
          states.get(2).name(),
          states.get(3).name(),
          states.get(4).name());
      pending.removeFirst();
    }
  }

  public synchronized StatusOverview overview(String range) {
    Duration span =
        switch (range) {
          case "24h" -> Duration.ofDays(1);
          case "7d" -> Duration.ofDays(7);
          default -> throw new ApiException(400, "VALIDATION_ERROR");
        };
    Instant now = Instant.now();
    var cached = cache.get(range);
    if (cached != null && cached.expires().isAfter(now)) return cached.data();
    Instant from = now.minus(span);
    List<Sample> samples = new ArrayList<>();
    try {
      if (pending.isEmpty() || pending.getLast().states().get(0) != OUTAGE) {
        samples =
            db.query(
                """
                select sampled_at,overall_status,db_latency_ms,db_status,auth_status,oidc_status,
                  mail_status,turnstile_status from service_status_sample
                where sampled_at > ? and sampled_at <= ? order by sampled_at,id
                """,
                (rs, n) ->
                    new Sample(
                        rs.getTimestamp(1).toInstant(),
                        State.valueOf(rs.getString(2)),
                        rs.getInt(3),
                        List.of(
                            State.valueOf(rs.getString(4)),
                            State.valueOf(rs.getString(5)),
                            State.valueOf(rs.getString(6)),
                            State.valueOf(rs.getString(7)),
                            State.valueOf(rs.getString(8)))),
                Timestamp.from(from),
                Timestamp.from(now));
      }
    } catch (DataAccessException e) {
      if (pending.isEmpty()) throw e;
    }
    for (Sample s : pending) if (s.at().isAfter(from)) samples.add(s);
    var data = StatusOverview.aggregate(range, from, now, samples);
    cache.put(range, new Snapshot(now.plusSeconds(15), data));
    return data;
  }
}
