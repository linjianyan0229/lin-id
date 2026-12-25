package com.linyan.id.common;

import java.net.URI;
import java.nio.file.*;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("prod")
public class ProductionChecks implements InitializingBean {
  private final String issuer, origin, keyPath, settingsKey;

  @Value("${id.games.allow-local-targets:false}")
  private boolean allowLocalTargets;

  public ProductionChecks(
      @Value("${id.issuer}") String i,
      @Value("${id.origin}") String o,
      @Value("${id.key-path}") String p,
      @Value("${id.settings-key:}") String settingsKey) {
    issuer = i;
    origin = o;
    keyPath = p;
    this.settingsKey = settingsKey;
  }

  public void afterPropertiesSet() {
    if (allowLocalTargets)
      throw new IllegalStateException("ID_GAMES_ALLOW_LOCAL is forbidden in production");
    com.linyan.id.settings.SettingCrypto.decodeKey(settingsKey);
    URI u = URI.create(issuer);
    if (!"https".equals(u.getScheme())
        || u.getHost() == null
        || !issuer.equals(origin)
        || u.getQuery() != null
        || u.getFragment() != null
        || (!u.getPath().isEmpty() && !u.getPath().equals("/")))
      throw new IllegalStateException("Production requires one HTTPS origin and matching issuer");
    if (!Files.isRegularFile(Path.of(keyPath)))
      throw new IllegalStateException("Provide the persistent production JWK before startup");
  }
}
