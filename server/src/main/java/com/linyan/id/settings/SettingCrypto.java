package com.linyan.id.settings;

import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermission;
import java.security.SecureRandom;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class SettingCrypto {
  private final SecretKeySpec key;
  private final SecureRandom random = new SecureRandom();

  public SettingCrypto(
      @Value("${id.settings-key:}") String configured,
      @Value("${id.key-path}") String keyPath,
      Environment env) {
    try {
      String value = configured.strip();
      if (value.isEmpty()) {
        if (Arrays.asList(env.getActiveProfiles()).contains("prod"))
          throw new IllegalStateException();
        Path path = Path.of(keyPath).toAbsolutePath().getParent().resolve("settings.key");
        Files.createDirectories(path.getParent());
        // A separate lock also protects readers from partially written keys.
        try (var channel =
                FileChannel.open(
                    path.resolveSibling("settings.key.lock"),
                    StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE);
            var lock = channel.lock()) {
          if (!Files.exists(path)) {
            byte[] bytes = new byte[32];
            random.nextBytes(bytes);
            Files.writeString(
                path, Base64.getEncoder().encodeToString(bytes), StandardOpenOption.CREATE_NEW);
            try {
              Files.setPosixFilePermissions(path, Set.of(PosixFilePermission.OWNER_READ));
            } catch (UnsupportedOperationException e) {
              path.toFile().setReadOnly();
            }
          }
          value = Files.readString(path).strip();
        }
      }
      key = new SecretKeySpec(decodeKey(value), "AES");
    } catch (Exception e) {
      throw new IllegalStateException("Settings encryption key is unavailable or invalid");
    }
  }

  public static byte[] decodeKey(String value) {
    try {
      byte[] bytes = Base64.getDecoder().decode(value);
      if (bytes.length != 32) throw new IllegalArgumentException();
      return bytes;
    } catch (Exception e) {
      throw new IllegalArgumentException("Invalid settings encryption key");
    }
  }

  public String encrypt(String plain) {
    try {
      byte[] iv = new byte[12];
      random.nextBytes(iv);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
      byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
      return "enc:v1:"
          + Base64.getEncoder()
              .encodeToString(
                  ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array());
    } catch (Exception e) {
      throw new IllegalStateException("Settings encryption failed");
    }
  }

  public String decrypt(String stored) {
    try {
      if (!stored.startsWith("enc:v1:")) throw new IllegalArgumentException();
      byte[] bytes = Base64.getDecoder().decode(stored.substring(7));
      if (bytes.length < 28) throw new IllegalArgumentException();
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, bytes, 0, 12));
      return new String(cipher.doFinal(bytes, 12, bytes.length - 12), StandardCharsets.UTF_8);
    } catch (Exception e) {
      throw new IllegalStateException("Settings decryption failed");
    }
  }
}
