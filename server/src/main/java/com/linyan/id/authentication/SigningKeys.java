package com.linyan.id.authentication;

import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.*;
import com.nimbusds.jose.proc.SecurityContext;
import java.nio.file.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.security.oauth2.jwt.*;

@Configuration
public class SigningKeys {
  public record Ring(RSAKey active, JWKSet published) {}

  @Bean
  Ring signingRing(@Value("${id.key-path}") String path, Environment environment) throws Exception {
    Path file = Path.of(path).toAbsolutePath();
    if (!Files.exists(file)) {
      if (Arrays.asList(environment.getActiveProfiles()).contains("prod"))
        throw new IllegalStateException("Production requires a preprovisioned signing key ring");
      Files.createDirectories(file.getParent());
      RSAKey key = new RSAKeyGenerator(2048).keyID(UUID.randomUUID().toString()).generate();
      Files.writeString(file, key.toJSONString(), StandardOpenOption.CREATE_NEW);
      try {
        Files.setPosixFilePermissions(
            file, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
      } catch (UnsupportedOperationException ignored) {
      }
    }
    String content = Files.readString(file);
    JWKSet ring =
        content.contains("\"keys\"") ? JWKSet.parse(content) : new JWKSet(RSAKey.parse(content));
    List<JWK> privateKeys = ring.getKeys().stream().filter(JWK::isPrivate).toList();
    if (privateKeys.size() != 1
        || !(privateKeys.get(0) instanceof RSAKey active)
        || active.size() < 2048
        || active.getKeyID() == null)
      throw new IllegalStateException(
          "Key ring requires exactly one private RSA signing key with kid");
    if (ring.getKeys().stream().map(JWK::getKeyID).distinct().count() != ring.getKeys().size())
      throw new IllegalStateException("Duplicate signing key IDs");
    return new Ring(active, ring);
  }

  @Bean
  JWKSource<SecurityContext> keys(Ring ring) {
    return new ImmutableJWKSet<>(ring.published());
  }

  @Bean
  JwtEncoder jwtEncoder(Ring ring) {
    return new NimbusJwtEncoder(new ImmutableJWKSet<SecurityContext>(new JWKSet(ring.active())));
  }
}
