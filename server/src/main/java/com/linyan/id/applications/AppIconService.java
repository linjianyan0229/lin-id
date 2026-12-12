package com.linyan.id.applications;

import com.linyan.id.common.ApiException;
import com.linyan.id.common.SafeImageValidator;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AppIconService {
  public static final int MAX_BYTES = 256 * 1024;
  public static final int MAX_DIMENSION = 1024;
  private final JdbcTemplate db;

  public AppIconService(JdbcTemplate db) {
    this.db = db;
  }

  public record IconData(byte[] bytes, String contentType, Instant updatedAt) {}

  public SafeImageValidator.ValidatedImage validate(MultipartFile file) {
    return SafeImageValidator.validate(
        file, MAX_BYTES, 16, MAX_DIMENSION, "ICON_INVALID", "ICON_TOO_LARGE");
  }

  public IconData loadIcon(String clientId) {
    var rows =
        db.query(
            "select icon_bytes,icon_content_type,icon_updated_at from client_metadata where"
                + " client_id=? and icon_bytes is not null",
            (rs, n) ->
                new IconData(rs.getBytes(1), rs.getString(2), rs.getTimestamp(3).toInstant()),
            clientId);
    if (rows.isEmpty()) throw new ApiException(404, "NOT_FOUND");
    return rows.get(0);
  }
}
