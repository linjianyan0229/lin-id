package com.linyan.id.games;

import com.linyan.id.audit.AuditService;
import com.linyan.id.common.*;
import java.time.Duration;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

@Service
public class GameMediaService {
  private final JdbcTemplate db;
  private final AuditService audit;

  GameMediaService(JdbcTemplate db, AuditService audit) {
    this.db = db;
    this.audit = audit;
  }

  private String kind(String value) {
    if (!Set.of("icon", "cover").contains(value)) throw new ApiException(404, "NOT_FOUND");
    return value.toUpperCase(Locale.ROOT);
  }

  @Transactional
  public void update(String actor, String id, String kind, MultipartFile file) {
    String key = kind(kind);
    if (file == null) db.update("delete from game_media where game_id=? and kind=?", id, key);
    else {
      boolean icon = key.equals("ICON");
      var image =
          SafeImageValidator.validate(
              file,
              icon ? 262144 : 2097152,
              icon ? 16 : 320,
              icon ? 1024 : 2560,
              "GAME_MEDIA_INVALID",
              "GAME_" + key + "_TOO_LARGE");
      db.update(
          """
          insert into game_media(game_id,kind,media_bytes,content_type) values(?,?,?,?)
          on conflict(game_id,kind) do update set media_bytes=excluded.media_bytes,
          content_type=excluded.content_type,updated_at=clock_timestamp()
          """,
          id,
          key,
          image.bytes(),
          image.contentType());
    }
    audit.record(actor, id, "GAME_MEDIA_UPDATED", "SUCCESS");
  }

  ResponseEntity<byte[]> load(String slug, String kind, boolean admin) {
    var rows =
        db.query(
            """
            select m.* from game_media m join game g on g.id=m.game_id
            where g.slug=? and m.kind=? and (g.status in ('ACTIVE','MAINTENANCE') or ?)
            """,
            (rs, i) ->
                ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(rs.getString("content_type")))
                    .lastModified(rs.getTimestamp("updated_at").toInstant())
                    .header("Content-Security-Policy", "default-src 'none'")
                    .header("X-Content-Type-Options", "nosniff")
                    .cacheControl(
                        admin
                            ? CacheControl.noStore()
                            : CacheControl.maxAge(Duration.ofDays(1)).cachePublic())
                    .body(rs.getBytes("media_bytes")),
            slug,
            kind(kind),
            admin);
    return rows.stream().findFirst().orElseThrow(() -> new ApiException(404, "NOT_FOUND"));
  }
}
