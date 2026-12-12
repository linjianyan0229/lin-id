package com.linyan.id.authentication;

import com.linyan.id.common.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class RateLimits {
  private final JdbcTemplate db;

  public RateLimits(JdbcTemplate db) {
    this.db = db;
  }

  public void hit(String key, int max, int seconds) {
    Integer hits =
        db.queryForObject(
            "insert into rate_limit(bucket,hits,expires_at) values(?,1,now()+(? * interval '1"
                + " second')) on conflict(bucket) do update set hits=case when"
                + " rate_limit.expires_at < now() then 1 else rate_limit.hits+1 end,"
                + " expires_at=case when rate_limit.expires_at < now() then excluded.expires_at"
                + " else rate_limit.expires_at end returning hits",
            Integer.class,
            key,
            seconds);
    if (hits != null && hits > max) throw new ApiException(429, "RATE_LIMITED");
  }
}
