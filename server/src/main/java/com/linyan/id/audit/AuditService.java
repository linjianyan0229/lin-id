package com.linyan.id.audit;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditService {
  private final JdbcTemplate db;

  public AuditService(JdbcTemplate db) {
    this.db = db;
  }

  // Keep delivery failures even when registration rolls back.
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void mailFailed(String id) {
    record(id, id, "MAIL_FAILED", "FAILURE");
  }

  public void record(String actor, String target, String action, String result) {
    db.update(
        "insert into audit_event(actor,target,action,result) values(?,?,?,?)",
        actor,
        target,
        action,
        result);
    if ("FAILURE".equals(result))
      org.slf4j.LoggerFactory.getLogger(AuditService.class)
          .warn("Security event failed: action={}", action);
  }
}
