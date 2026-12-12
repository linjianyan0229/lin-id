package com.linyan.id.announcement;

import com.linyan.id.audit.AuditService;
import com.linyan.id.common.ApiException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AnnouncementService {
  public enum Level {
    INFO,
    WARNING,
    MAINTENANCE,
    CRITICAL
  }

  public enum Placement {
    ALL,
    AUTH,
    WORKSPACE,
    STATUS
  }

  public enum Filter {
    ALL,
    LIVE,
    SCHEDULED,
    EXPIRED,
    DISABLED
  }

  public record Input(
      String titleZh,
      String titleEn,
      String contentZh,
      String contentEn,
      Level level,
      Placement placement,
      boolean pinned,
      Boolean dismissible,
      Boolean active,
      Instant startsAt,
      Instant endsAt,
      boolean confirmed) {}

  public record View(
      String id,
      String titleZh,
      String titleEn,
      String contentZh,
      String contentEn,
      String level,
      String placement,
      boolean pinned,
      boolean dismissible,
      boolean active,
      Instant startsAt,
      Instant endsAt,
      Instant createdAt,
      Instant updatedAt,
      String status) {}

  private final JdbcTemplate db;
  private final AuditService audit;

  public AnnouncementService(JdbcTemplate db, AuditService audit) {
    this.db = db;
    this.audit = audit;
  }

  private static final String STATE =
      """
      case when not active then 'DISABLED'
           when starts_at > now() then 'SCHEDULED'
           when ends_at <= now() then 'EXPIRED'
           else 'LIVE' end
      """;
  private static final String SELECT = "select *, " + STATE + " as status from announcement ";

  private static Instant instant(Timestamp value) {
    return value == null ? null : value.toInstant();
  }

  private static Timestamp timestamp(Instant value) {
    return value == null ? null : Timestamp.from(value);
  }

  private static final RowMapper<View> ROW =
      (rs, n) ->
          new View(
              rs.getString("id"),
              rs.getString("title_zh"),
              rs.getString("title_en"),
              rs.getString("content_zh"),
              rs.getString("content_en"),
              rs.getString("level"),
              rs.getString("placement"),
              rs.getBoolean("pinned"),
              rs.getBoolean("dismissible"),
              rs.getBoolean("active"),
              instant(rs.getTimestamp("starts_at")),
              instant(rs.getTimestamp("ends_at")),
              instant(rs.getTimestamp("created_at")),
              instant(rs.getTimestamp("updated_at")),
              rs.getString("status"));

  public List<View> listActive(Placement placement) {
    return db.query(
        SELECT
            + """
where active and (starts_at is null or starts_at<=now()) and (ends_at is null or ends_at>now())
  and (placement='ALL' or placement=?) order by pinned desc, created_at desc, id limit 20
""",
        ROW,
        placement.name());
  }

  @Transactional(readOnly = true)
  public Object listAdmin(Filter filter, int page, int size) {
    if (page < 1 || page > 1000000) throw new ApiException(400, "VALIDATION_ERROR");
    size = Math.min(100, Math.max(1, size));
    String where = " where (?='ALL' or " + STATE + " = ?)";
    var items =
        db.query(
            SELECT + where + " order by pinned desc, created_at desc, id limit ? offset ?",
            ROW,
            filter.name(),
            filter.name(),
            size,
            (page - 1) * size);
    var total =
        db.queryForObject(
            "select count(*) from announcement" + where, Long.class, filter.name(), filter.name());
    return Map.of("items", items, "total", total, "page", page, "size", size);
  }

  private static String text(String value, int max) {
    String result = Objects.toString(value, "").strip();
    if (result.length() > max || result.indexOf(0) >= 0)
      throw new ApiException(400, "VALIDATION_ERROR");
    return result;
  }

  @Transactional
  public View save(String actor, String id, Input r) {
    String zh = text(r.titleZh, 160), en = text(r.titleEn, 160);
    String bodyZh = text(r.contentZh, 10000), bodyEn = text(r.contentEn, 10000);
    if (!r.confirmed
        || r.level == null
        || r.placement == null
        || ((zh.isEmpty() || bodyZh.isEmpty()) && (en.isEmpty() || bodyEn.isEmpty())))
      throw new ApiException(400, "VALIDATION_ERROR");
    if (r.startsAt != null && r.endsAt != null && !r.endsAt.isAfter(r.startsAt))
      throw new ApiException(400, "ANNOUNCEMENT_WINDOW_INVALID");
    boolean create = id == null;
    if (create) id = UUID.randomUUID().toString();
    String sql =
        create
            ? """
insert into announcement(title_zh,title_en,content_zh,content_en,level,placement,pinned,
    dismissible,active,starts_at,ends_at,id,created_by) values(?,?,?,?,?,?,?,?,?,?,?,?,?)
"""
            : """
update announcement set title_zh=?,title_en=?,content_zh=?,content_en=?,level=?,placement=?,
    pinned=?,dismissible=?,active=?,starts_at=?,ends_at=?,updated_at=clock_timestamp() where id=?
""";
    var args =
        new ArrayList<Object>(
            Arrays.asList(
                zh.isEmpty() ? en : zh,
                en.isEmpty() ? zh : en,
                bodyZh.isEmpty() ? bodyEn : bodyZh,
                bodyEn.isEmpty() ? bodyZh : bodyEn,
                r.level.name(),
                r.placement.name(),
                r.pinned,
                !Boolean.FALSE.equals(r.dismissible),
                !Boolean.FALSE.equals(r.active),
                timestamp(r.startsAt),
                timestamp(r.endsAt),
                id));
    if (create) args.add(actor);
    changed(
        db.update(sql, args.toArray()),
        actor,
        id,
        create ? "ANNOUNCEMENT_CREATED" : "ANNOUNCEMENT_UPDATED");
    return db.queryForObject(SELECT + "where id=?", ROW, id);
  }

  private void changed(int rows, String actor, String id, String action) {
    if (rows == 0) throw new ApiException(404, "NOT_FOUND");
    audit.record(actor, id, action, "SUCCESS");
  }

  @Transactional
  public void setStatus(String actor, String id, boolean active) {
    changed(
        db.update(
            "update announcement set active=?,updated_at=clock_timestamp() where id=?", active, id),
        actor,
        id,
        "ANNOUNCEMENT_STATUS");
  }

  @Transactional
  public void delete(String actor, String id) {
    changed(
        db.update("delete from announcement where id=?", id), actor, id, "ANNOUNCEMENT_DELETED");
  }
}
