package com.linyan.id.sessions;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class SessionService {
  private final JdbcTemplate db;

  public SessionService(JdbcTemplate db) {
    this.db = db;
  }

  public void invalidate(String user, String keep) {
    if (keep == null) db.update("delete from spring_session where principal_name=?", user);
    else
      db.update("delete from spring_session where principal_name=? and session_id<>?", user, keep);
  }

  public void revokeTokens(String user) {
    db.update("delete from oauth2_authorization where principal_name=?", user);
  }

  public List<Map<String, Object>> list(String user, String current) {
    return db.query(
        "select session_id,creation_time,last_access_time,max_inactive_interval from spring_session"
            + " where principal_name=? and expiry_time>? order by last_access_time desc",
        (rs, n) ->
            Map.<String, Object>of(
                "id",
                rs.getString(1),
                "createdAt",
                java.time.Instant.ofEpochMilli(rs.getLong(2)).toString(),
                "lastAccessAt",
                java.time.Instant.ofEpochMilli(rs.getLong(3)).toString(),
                "current",
                Objects.equals(current, rs.getString(1))),
        user,
        System.currentTimeMillis());
  }

  public void remove(String user, String id) {
    db.update("delete from spring_session where principal_name=? and session_id=?", user, id);
  }
}
