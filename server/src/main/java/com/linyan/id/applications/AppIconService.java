package com.linyan.id.applications;

import com.linyan.id.common.ApiException;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Instant;
import javax.imageio.ImageIO;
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

  public record ValidatedIcon(byte[] bytes, String contentType) {}

  public record IconData(byte[] bytes, String contentType, Instant updatedAt) {}

  public ValidatedIcon validate(MultipartFile file) {
    if (file == null || file.isEmpty()) throw new ApiException(400, "ICON_INVALID");
    if (file.getSize() > MAX_BYTES) throw new ApiException(400, "ICON_TOO_LARGE");
    try {
      byte[] bytes = file.getBytes();
      String type = type(bytes);
      int[] dimensions = dimensions(bytes, type);
      if (dimensions[0] < 16
          || dimensions[1] < 16
          || dimensions[0] > MAX_DIMENSION
          || dimensions[1] > MAX_DIMENSION) throw new ApiException(400, "ICON_INVALID");
      if (!type.equals("image/webp")) {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
        if (image == null
            || image.getWidth() != dimensions[0]
            || image.getHeight() != dimensions[1]) throw new ApiException(400, "ICON_INVALID");
      }
      return new ValidatedIcon(bytes, type);
    } catch (ApiException e) {
      throw e;
    } catch (IOException | RuntimeException e) {
      throw new ApiException(400, "ICON_INVALID");
    }
  }

  private String type(byte[] b) {
    if (b.length >= 8
        && (b[0] & 255) == 0x89
        && b[1] == 0x50
        && b[2] == 0x4e
        && b[3] == 0x47
        && b[4] == 0x0d
        && b[5] == 0x0a
        && b[6] == 0x1a
        && b[7] == 0x0a) return "image/png";
    if (b.length >= 3 && (b[0] & 255) == 0xff && (b[1] & 255) == 0xd8 && (b[2] & 255) == 0xff)
      return "image/jpeg";
    if (b.length >= 12 && ascii(b, 0, "RIFF") && ascii(b, 8, "WEBP")) return "image/webp";
    throw new ApiException(400, "ICON_INVALID");
  }

  private boolean ascii(byte[] b, int offset, String expected) {
    for (int i = 0; i < expected.length(); i++)
      if (b[offset + i] != expected.charAt(i)) return false;
    return true;
  }

  private int[] dimensions(byte[] b, String type) {
    if (type.equals("image/png")) {
      if (b.length < 24 || !ascii(b, 12, "IHDR")) throw new ApiException(400, "ICON_INVALID");
      return new int[] {readInt(b, 16), readInt(b, 20)};
    }
    if (type.equals("image/webp")) {
      validateWebpContainer(b);
      if (b.length < 30) throw new ApiException(400, "ICON_INVALID");
      if (ascii(b, 12, "VP8X")) return new int[] {1 + le24(b, 24), 1 + le24(b, 27)};
      if (ascii(b, 12, "VP8L") && (b[20] & 255) == 0x2f) {
        int w = (b[21] & 255) | ((b[22] & 0x3f) << 8);
        int h = ((b[22] & 0xc0) >>> 6) | ((b[23] & 255) << 2) | ((b[24] & 0x0f) << 10);
        return new int[] {w + 1, h + 1};
      }
      if (ascii(b, 12, "VP8 ")
          && (b[23] & 255) == 0x9d
          && (b[24] & 255) == 0x01
          && (b[25] & 255) == 0x2a)
        return new int[] {
          (b[26] & 255 | ((b[27] & 0x3f) << 8)), (b[28] & 255 | ((b[29] & 0x3f) << 8))
        };
      throw new ApiException(400, "ICON_INVALID");
    }
    try {
      try (var stream = ImageIO.createImageInputStream(new ByteArrayInputStream(b))) {
        var readers = ImageIO.getImageReaders(stream);
        if (!readers.hasNext()) throw new ApiException(400, "ICON_INVALID");
        var reader = readers.next();
        try {
          reader.setInput(stream, true, true);
          return new int[] {reader.getWidth(0), reader.getHeight(0)};
        } finally {
          reader.dispose();
        }
      }
    } catch (IOException e) {
      throw new ApiException(400, "ICON_INVALID");
    }
  }

  private int readInt(byte[] b, int p) {
    return ((b[p] & 255) << 24)
        | ((b[p + 1] & 255) << 16)
        | ((b[p + 2] & 255) << 8)
        | (b[p + 3] & 255);
  }

  private int le24(byte[] b, int p) {
    return (b[p] & 255) | ((b[p + 1] & 255) << 8) | ((b[p + 2] & 255) << 16);
  }

  private long le32(byte[] b, int p) {
    return Integer.toUnsignedLong(Integer.reverseBytes(readInt(b, p)));
  }

  private void validateWebpContainer(byte[] bytes) {
    if (bytes.length < 30 || le32(bytes, 4) + 8 != bytes.length)
      throw new ApiException(400, "ICON_INVALID");
    boolean frame = false;
    int offset = 12;
    while (offset + 8 <= bytes.length) {
      long size = le32(bytes, offset + 4);
      long end = offset + 8L + size + (size & 1);
      if (end > bytes.length || size == 0) throw new ApiException(400, "ICON_INVALID");
      if (ascii(bytes, offset, "VP8 ")
          || ascii(bytes, offset, "VP8L")
          || ascii(bytes, offset, "ANMF")) {
        if (size < 10) throw new ApiException(400, "ICON_INVALID");
        frame = true;
      }
      if (offset == 12 && ascii(bytes, offset, "VP8X") && size != 10)
        throw new ApiException(400, "ICON_INVALID");
      offset = (int) end;
    }
    if (offset != bytes.length || !frame) throw new ApiException(400, "ICON_INVALID");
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
