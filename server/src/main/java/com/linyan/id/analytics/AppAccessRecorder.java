package com.linyan.id.analytics;

import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AppAccessRecorder {
  private final JdbcTemplate db;
  private final TransactionTemplate transaction;

  public AppAccessRecorder(JdbcTemplate db, PlatformTransactionManager manager) {
    this.db = db;
    transaction = new TransactionTemplate(manager);
    // A failed analytics write must also leave any surrounding protocol transaction usable.
    transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  public void record(String userId, String clientId, String eventType) {
    if (userId == null || userId.isBlank() || clientId == null || clientId.isBlank()) return;
    if (!"TOKEN_ISSUED".equals(eventType) && !"USERINFO".equals(eventType)) return;
    try {
      transaction.executeWithoutResult(
          status ->
              db.update(
                  "insert into app_access_event(user_id,client_id,event_type) values(?,?,?)",
                  userId,
                  clientId,
                  eventType));
    } catch (RuntimeException e) {
      LoggerFactory.getLogger(AppAccessRecorder.class)
          .warn("Access event recording failed ({})", e.getClass().getSimpleName());
    }
  }
}
