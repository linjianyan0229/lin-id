package com.linyan.id.account;

import com.linyan.id.audit.AuditService;
import com.linyan.id.common.SafeImageValidator;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AvatarService {
  public static final int MAX_BYTES = 5 * 1024 * 1024;
  public static final int MIN_DIMENSION = 16, MAX_DIMENSION = 4096;
  private final JdbcTemplate db;
  private final AuditService audit;

  public AvatarService(JdbcTemplate db, AuditService audit) {
    this.db = db;
    this.audit = audit;
  }

  public record AvatarData(byte[] bytes, String contentType, Instant updatedAt) {}

  @Transactional
  public void upload(String userId, MultipartFile file) {
    var image =
        SafeImageValidator.validate(
            file, MAX_BYTES, MIN_DIMENSION, MAX_DIMENSION, "AVATAR_INVALID", "AVATAR_TOO_LARGE");
    db.update(
        """
        insert into user_avatar(user_id,avatar_bytes,content_type) values(?,?,?)
        on conflict(user_id) do update set avatar_bytes=excluded.avatar_bytes,
          content_type=excluded.content_type, updated_at=clock_timestamp()
        """,
        userId,
        image.bytes(),
        image.contentType());
    audit.record(userId, userId, "AVATAR_UPDATED", "SUCCESS");
  }

  @Transactional
  public void reset(String userId) {
    db.update("delete from user_avatar where user_id=?", userId);
    audit.record(userId, userId, "AVATAR_RESET", "SUCCESS");
  }

  public Optional<AvatarData> load(String userId) {
    return db
        .query(
            "select avatar_bytes,content_type,updated_at from user_avatar where user_id=?",
            (rs, n) ->
                new AvatarData(rs.getBytes(1), rs.getString(2), rs.getTimestamp(3).toInstant()),
            userId)
        .stream()
        .findFirst();
  }
}
