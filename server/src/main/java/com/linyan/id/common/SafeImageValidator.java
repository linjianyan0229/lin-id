package com.linyan.id.common;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import org.springframework.web.multipart.MultipartFile;

public final class SafeImageValidator {
  private SafeImageValidator() {}

  public record ValidatedImage(byte[] bytes, String contentType) {}

  public static ValidatedImage validate(
      MultipartFile file,
      int maxBytes,
      int minDim,
      int maxDim,
      String invalidCode,
      String tooLargeCode) {
    if (file == null || file.isEmpty()) throw new ApiException(400, invalidCode);
    if (file.getSize() > maxBytes) throw new ApiException(400, tooLargeCode);
    try {
      byte[] bytes = file.getBytes();
      String type = type(bytes);
      int[] dimensions = dimensions(bytes, type);
      if (dimensions[0] < minDim
          || dimensions[1] < minDim
          || dimensions[0] > maxDim
          || dimensions[1] > maxDim) throw new IllegalArgumentException();
      if (!type.equals("image/webp")) {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
        if (image == null
            || image.getWidth() != dimensions[0]
            || image.getHeight() != dimensions[1]) throw new IllegalArgumentException();
      }
      return new ValidatedImage(bytes, type);
    } catch (IOException | RuntimeException e) {
      throw new ApiException(400, invalidCode);
    }
  }

  private static String type(byte[] b) {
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
    throw new IllegalArgumentException();
  }

  private static boolean ascii(byte[] b, int offset, String expected) {
    for (int i = 0; i < expected.length(); i++)
      if (b[offset + i] != expected.charAt(i)) return false;
    return true;
  }

  private static int[] dimensions(byte[] b, String type) {
    if (type.equals("image/png")) {
      if (b.length < 24 || !ascii(b, 12, "IHDR")) throw new IllegalArgumentException();
      return new int[] {readInt(b, 16), readInt(b, 20)};
    }
    if (type.equals("image/webp")) {
      validateWebpContainer(b);
      if (b.length < 30) throw new IllegalArgumentException();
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
      throw new IllegalArgumentException();
    }
    try {
      try (var stream = ImageIO.createImageInputStream(new ByteArrayInputStream(b))) {
        var readers = ImageIO.getImageReaders(stream);
        if (!readers.hasNext()) throw new IllegalArgumentException();
        var reader = readers.next();
        try {
          reader.setInput(stream, true, true);
          return new int[] {reader.getWidth(0), reader.getHeight(0)};
        } finally {
          reader.dispose();
        }
      }
    } catch (IOException e) {
      throw new IllegalArgumentException();
    }
  }

  private static int readInt(byte[] b, int p) {
    return ((b[p] & 255) << 24)
        | ((b[p + 1] & 255) << 16)
        | ((b[p + 2] & 255) << 8)
        | (b[p + 3] & 255);
  }

  private static int le24(byte[] b, int p) {
    return (b[p] & 255) | ((b[p + 1] & 255) << 8) | ((b[p + 2] & 255) << 16);
  }

  private static long le32(byte[] b, int p) {
    return Integer.toUnsignedLong(Integer.reverseBytes(readInt(b, p)));
  }

  private static void validateWebpContainer(byte[] bytes) {
    if (bytes.length < 30 || le32(bytes, 4) + 8 != bytes.length)
      throw new IllegalArgumentException();
    boolean frame = false;
    int offset = 12;
    while (offset + 8 <= bytes.length) {
      long size = le32(bytes, offset + 4);
      long end = offset + 8L + size + (size & 1);
      if (end > bytes.length || size == 0) throw new IllegalArgumentException();
      if (ascii(bytes, offset, "VP8 ")
          || ascii(bytes, offset, "VP8L")
          || ascii(bytes, offset, "ANMF")) {
        if (size < 10) throw new IllegalArgumentException();
        frame = true;
      }
      if (offset == 12 && ascii(bytes, offset, "VP8X") && size != 10)
        throw new IllegalArgumentException();
      offset = (int) end;
    }
    if (offset != bytes.length || !frame) throw new IllegalArgumentException();
  }
}
