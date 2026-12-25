package com.linyan.id.notification;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ExpiredRecords {
  private final JdbcTemplate db;

  public ExpiredRecords(JdbcTemplate db) {
    this.db = db;
  }

  @Scheduled(fixedDelay = 3600000)
  public void clean() {
    db.update("delete from game_launch_ticket where expires_at < now() - interval '1 day'");
    db.update("delete from game_launch_log where started_at < now() - interval '365 days'");
    db.update("delete from verification_token where expires_at<now()");
    db.update("delete from service_status_sample where sampled_at < now() - interval '30 days'");
    db.update("delete from rate_limit where expires_at<now()");
    db.update("delete from audit_event where created_at<now()-interval '365 days'");
    db.update("delete from app_access_event where created_at < now() - interval '365 days'");
  }
}
