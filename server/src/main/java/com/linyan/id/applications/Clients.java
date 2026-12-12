package com.linyan.id.applications;

import com.linyan.id.audit.AuditService;
import com.linyan.id.common.ApiException;
import com.linyan.id.settings.SystemSettingsService;
import java.net.URI;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.server.authorization.client.*;
import org.springframework.security.oauth2.server.authorization.settings.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Clients implements RegisteredClientRepository {
  private final JdbcRegisteredClientRepository delegate;
  private final JdbcTemplate db;
  private final PasswordEncoder passwords;
  private final AuditService audit;
  private final SystemSettingsService settings;
  private final String issuer;

  public Clients(
      JdbcTemplate db,
      PasswordEncoder passwords,
      AuditService audit,
      SystemSettingsService settings,
      @Value("${id.issuer}") String issuer) {
    this.db = db;
    this.delegate = new JdbcRegisteredClientRepository(db);
    this.passwords = passwords;
    this.audit = audit;
    this.settings = settings;
    this.issuer = issuer.replaceAll("/+$", "");
  }

  public void save(RegisteredClient c) {
    delegate.save(c);
  }

  public RegisteredClient findById(String id) {
    return delegate.findById(id);
  }

  public RegisteredClient findByClientId(String id) {
    var c = delegate.findByClientId(id);
    return c != null && enabled(id) ? c : null;
  }

  public boolean enabled(String id) {
    return Boolean.TRUE.equals(
        db.queryForObject(
            "select exists(select 1 from client_status where client_id=? and enabled=true)",
            Boolean.class,
            id));
  }

  public RegisteredClient raw(String id) {
    var c = delegate.findByClientId(id);
    if (c == null) throw new ApiException(404, "NOT_FOUND");
    return c;
  }

  public Map<String, Object> view(RegisteredClient c) {
    Map<String, Object> result =
        new LinkedHashMap<>(
            Map.of(
                "id",
                c.getClientId(),
                "name",
                c.getClientName(),
                "type",
                c.getClientAuthenticationMethods().contains(ClientAuthenticationMethod.NONE)
                    ? "PUBLIC"
                    : "CONFIDENTIAL",
                "redirectUris",
                c.getRedirectUris(),
                "scopes",
                c.getScopes(),
                "enabled",
                enabled(c.getClientId())));
    var rows =
        db.queryForList(
            "select"
                + " m.homepage_url,m.backend_callback_url,m.frontend_callback_url,m.icon_updated_at,m.disabled_by_admin,e.normalized"
                + " owner_email,m.created_at,m.updated_at from client_metadata m left join"
                + " identity_email e on e.user_id=m.owner_user_id where m.client_id=?",
            c.getClientId());
    var m = rows.isEmpty() ? Map.<String, Object>of() : rows.get(0);
    Object updated = m.get("icon_updated_at");
    long version = updated instanceof java.sql.Timestamp t ? t.getTime() : 0L;
    result.put("homepageUrl", Objects.toString(m.get("homepage_url"), ""));
    result.put("backendCallbackUrl", Objects.toString(m.get("backend_callback_url"), ""));
    result.put("frontendCallbackUrl", Objects.toString(m.get("frontend_callback_url"), ""));
    result.put("hasIcon", updated != null);
    result.put(
        "iconUrl", updated == null ? "" : "/api/v1/apps/" + c.getClientId() + "/icon?v=" + version);
    result.put("ownerEmail", Objects.toString(m.get("owner_email"), ""));
    result.put("disabledByAdmin", Boolean.TRUE.equals(m.get("disabled_by_admin")));
    result.put(
        "createdAt",
        m.get("created_at") instanceof java.sql.Timestamp t
            ? t.toInstant().toString()
            : Objects.toString(c.getClientIdIssuedAt(), ""));
    result.put(
        "updatedAt",
        m.get("updated_at") instanceof java.sql.Timestamp t
            ? t.toInstant().toString()
            : Objects.toString(c.getClientIdIssuedAt(), ""));
    return result;
  }

  public List<Map<String, Object>> list(int offset, int size) {
    return db
        .queryForList(
            "select client_id from oauth2_registered_client order by client_id limit ? offset ?",
            String.class,
            size,
            offset)
        .stream()
        .map(id -> view(raw(id)))
        .toList();
  }

  public static String secret() {
    byte[] b = new byte[32];
    new SecureRandom().nextBytes(b);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
  }

  @Transactional
  public Map<String, Object> upsert(
      String actor,
      String id,
      String name,
      String type,
      List<String> uris,
      Set<String> scopes,
      boolean create) {
    if (name == null
        || name.isBlank()
        || name.length() > 100
        || !Set.of("PUBLIC", "CONFIDENTIAL").contains(type)
        || uris == null
        || uris.isEmpty()
        || uris.size() > 10
        || scopes == null
        || !Set.of("openid", "profile", "email").containsAll(scopes)
        || !scopes.contains("openid")) throw new ApiException(400, "VALIDATION_ERROR");
    for (String value : uris) {
      try {
        URI u = URI.create(value);
        boolean local = Set.of("127.0.0.1", "localhost", "[::1]").contains(u.getHost());
        if (u.getHost() == null
            || u.getFragment() != null
            || u.getUserInfo() != null
            || value.contains("*")
            || !("https".equals(u.getScheme()) || ("http".equals(u.getScheme()) && local)))
          throw new IllegalArgumentException();
      } catch (Exception e) {
        throw new ApiException(400, "VALIDATION_ERROR");
      }
    }
    String issued = null;
    RegisteredClient.Builder b;
    if (create) {
      if (id == null || !id.matches("[a-zA-Z0-9_-]{3,80}") || delegate.findByClientId(id) != null)
        throw new ApiException(409, "CONFLICT");
      b = RegisteredClient.withId(UUID.randomUUID().toString()).clientId(id);
      if ("CONFIDENTIAL".equals(type)) {
        issued = secret();
        b.clientSecret(passwords.encode(issued))
            .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
            .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN);
      } else b.clientAuthenticationMethod(ClientAuthenticationMethod.NONE);
      b.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE);
    } else {
      var old = raw(id);
      String existing =
          old.getClientAuthenticationMethods().contains(ClientAuthenticationMethod.NONE)
              ? "PUBLIC"
              : "CONFIDENTIAL";
      if (!existing.equals(type)) throw new ApiException(400, "VALIDATION_ERROR");
      b = RegisteredClient.from(old);
    }
    b.clientName(name.strip())
        .redirectUris(
            v -> {
              v.clear();
              v.addAll(uris);
            })
        .scopes(
            v -> {
              v.clear();
              v.addAll(scopes);
            })
        .clientSettings(
            ClientSettings.builder()
                .requireProofKey(true)
                .requireAuthorizationConsent(true)
                .build())
        .tokenSettings(
            TokenSettings.builder()
                .authorizationCodeTimeToLive(Duration.ofMinutes(2))
                .accessTokenTimeToLive(Duration.ofMinutes(5))
                .refreshTokenTimeToLive(Duration.ofDays(7))
                .reuseRefreshTokens(false)
                .build());
    save(b.build());
    if (create) db.update("insert into client_status(client_id) values(?)", id);
    else {
      db.update("delete from oauth2_authorization where registered_client_id=?", raw(id).getId());
      db.update(
          "delete from oauth2_authorization_consent where registered_client_id=?", raw(id).getId());
    }
    audit.record(actor, id, create ? "CLIENT_CREATED" : "CLIENT_UPDATED", "SUCCESS");
    var result = new LinkedHashMap<>(view(raw(id)));
    if (issued != null) result.put("secret", issued);
    return result;
  }

  @Transactional
  public void status(String actor, String id, boolean enabled) {
    var c = raw(id);
    db.update("update client_status set enabled=? where client_id=?", enabled, id);
    db.update(
        "update client_metadata set disabled_by_admin=?,updated_at=now() where client_id=?",
        !enabled,
        id);
    if (!enabled) {
      db.update("delete from oauth2_authorization where registered_client_id=?", c.getId());
      db.update("delete from oauth2_authorization_consent where registered_client_id=?", c.getId());
    }
    audit.record(actor, id, "CLIENT_STATUS", "SUCCESS");
  }

  @Transactional
  public Map<String, String> reset(String actor, String id) {
    var c = raw(id);
    if (c.getClientAuthenticationMethods().contains(ClientAuthenticationMethod.NONE))
      throw new ApiException(400, "VALIDATION_ERROR");
    String value = secret();
    save(RegisteredClient.from(c).clientSecret(passwords.encode(value)).build());
    db.update("delete from oauth2_authorization where registered_client_id=?", c.getId());
    audit.record(actor, id, "CLIENT_SECRET_RESET", "SUCCESS");
    return Map.of("secret", value);
  }

  public record UserAppInput(
      String name,
      String homepageUrl,
      String backendCallbackUrl,
      String frontendCallbackUrl,
      String type,
      Set<String> scopes) {}

  public List<Map<String, Object>> listByOwner(String userId) {
    return db
        .queryForList(
            "select client_id from client_metadata where owner_user_id=? order by created_at desc",
            String.class,
            userId)
        .stream()
        .map(id -> view(raw(id)))
        .toList();
  }

  public Map<String, Object> getOwned(String userId, String clientId) {
    Integer count =
        db.queryForObject(
            "select count(*) from client_metadata where client_id=? and owner_user_id=?",
            Integer.class,
            clientId,
            userId);
    if (count == null || count == 0) throw new ApiException(404, "NOT_FOUND");
    return view(raw(clientId));
  }

  public static String normalizeHomepageUrl(String raw) {
    if (raw == null || raw.isBlank() || raw.length() > 512 || raw.contains("*"))
      throw new ApiException(400, "VALIDATION_ERROR");
    try {
      URI u = URI.create(raw.strip());
      boolean local = loopback(u.getHost());
      if (u.getHost() == null
          || u.getUserInfo() != null
          || u.getFragment() != null
          || u.getQuery() != null
          || !("https".equalsIgnoreCase(u.getScheme())
              || ("http".equalsIgnoreCase(u.getScheme()) && local)))
        throw new IllegalArgumentException();
      String value = u.toASCIIString();
      while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
      return value;
    } catch (Exception e) {
      throw new ApiException(400, "VALIDATION_ERROR");
    }
  }

  private static boolean loopback(String host) {
    return host != null
        && Set.of("127.0.0.1", "localhost", "[::1]", "::1").contains(host.toLowerCase(Locale.ROOT));
  }

  public static String defaultBackendCallback(String baseUrl) {
    return baseUrl + "/api/auth/linyan/callback";
  }

  public static String defaultFrontendCallback(String baseUrl) {
    return baseUrl + "/auth/callback";
  }

  private static int effectivePort(URI u) {
    return u.getPort() >= 0 ? u.getPort() : "https".equalsIgnoreCase(u.getScheme()) ? 443 : 80;
  }

  public static void validateSameOriginCallback(String homepageUrl, String callbackUrl) {
    try {
      URI home = URI.create(homepageUrl), callback = URI.create(callbackUrl);
      boolean local = loopback(home.getHost()) && loopback(callback.getHost());
      if (callbackUrl == null
          || callbackUrl.isBlank()
          || callbackUrl.length() > 512
          || callbackUrl.contains("*")
          || home.getHost() == null
          || callback.getHost() == null
          || callback.getUserInfo() != null
          || callback.getFragment() != null
          || !("https".equalsIgnoreCase(callback.getScheme())
              || ("http".equalsIgnoreCase(callback.getScheme()) && loopback(callback.getHost())))
          || !Objects.equals(
              home.getScheme().toLowerCase(Locale.ROOT),
              callback.getScheme().toLowerCase(Locale.ROOT))
          || !Objects.equals(
              home.getHost().toLowerCase(Locale.ROOT), callback.getHost().toLowerCase(Locale.ROOT))
          || (!local && effectivePort(home) != effectivePort(callback)))
        throw new IllegalArgumentException();
    } catch (Exception e) {
      throw new ApiException(400, "CALLBACK_ORIGIN_MISMATCH");
    }
  }

  private Map<String, Object> userView(String id) {
    return view(raw(id));
  }

  @Transactional
  public Map<String, Object> createForUser(String userId, UserAppInput input) {
    db.queryForObject("select id from id_user where id=? for update", String.class, userId);
    var policy = settings.registration();
    if (!policy.allowUserAppCreation()) throw new ApiException(403, "APP_CREATION_DISABLED");
    Integer count =
        db.queryForObject(
            "select count(*) from client_metadata where owner_user_id=?", Integer.class, userId);
    if (count != null && count >= policy.maxAppsPerUser())
      throw new ApiException(400, "APP_QUOTA_EXCEEDED");
    String homepage = normalizeHomepageUrl(input.homepageUrl());
    String backend =
        input.backendCallbackUrl() == null || input.backendCallbackUrl().isBlank()
            ? defaultBackendCallback(homepage)
            : input.backendCallbackUrl().strip();
    String frontend =
        input.frontendCallbackUrl() == null || input.frontendCallbackUrl().isBlank()
            ? defaultFrontendCallback(homepage)
            : input.frontendCallbackUrl().strip();
    validateSameOriginCallback(homepage, backend);
    validateSameOriginCallback(homepage, frontend);
    String type = input.type() == null || input.type().isBlank() ? "CONFIDENTIAL" : input.type();
    Set<String> scopes =
        input.scopes() == null ? Set.of("openid", "profile", "email") : input.scopes();
    String id = null;
    for (int attempt = 0; attempt < 5; attempt++) {
      byte[] random = new byte[12];
      new SecureRandom().nextBytes(random);
      String candidate =
          "ly_app_"
              + Base64.getUrlEncoder()
                  .withoutPadding()
                  .encodeToString(random)
                  .toLowerCase(Locale.ROOT);
      if (delegate.findByClientId(candidate) == null) {
        id = candidate;
        break;
      }
    }
    if (id == null) throw new ApiException(503, "INTERNAL_ERROR");
    Map<String, Object> created =
        upsert(userId, id, input.name(), type, List.of(backend, frontend), scopes, true);
    db.update(
        "insert into"
            + " client_metadata(client_id,owner_user_id,homepage_url,backend_callback_url,frontend_callback_url)"
            + " values(?,?,?,?,?)",
        id,
        userId,
        homepage,
        backend,
        frontend);
    var result = new LinkedHashMap<>(userView(id));
    if (created.containsKey("secret")) result.put("secret", created.get("secret"));
    return result;
  }

  @Transactional
  public Map<String, Object> updateForUser(String userId, String id, UserAppInput input) {
    getOwned(userId, id);
    var old = raw(id);
    String type =
        old.getClientAuthenticationMethods().contains(ClientAuthenticationMethod.NONE)
            ? "PUBLIC"
            : "CONFIDENTIAL";
    String homepage = normalizeHomepageUrl(input.homepageUrl());
    String backend =
        input.backendCallbackUrl() == null || input.backendCallbackUrl().isBlank()
            ? defaultBackendCallback(homepage)
            : input.backendCallbackUrl().strip();
    String frontend =
        input.frontendCallbackUrl() == null || input.frontendCallbackUrl().isBlank()
            ? defaultFrontendCallback(homepage)
            : input.frontendCallbackUrl().strip();
    validateSameOriginCallback(homepage, backend);
    validateSameOriginCallback(homepage, frontend);
    Set<String> scopes = input.scopes() == null ? old.getScopes() : input.scopes();
    upsert(userId, id, input.name(), type, List.of(backend, frontend), scopes, false);
    db.update(
        "update client_metadata set"
            + " homepage_url=?,backend_callback_url=?,frontend_callback_url=?,updated_at=now()"
            + " where client_id=?",
        homepage,
        backend,
        frontend,
        id);
    return userView(id);
  }

  @Transactional
  public void updateIconForUser(String userId, String id, byte[] bytes, String type) {
    getOwned(userId, id);
    db.update(
        "update client_metadata set"
            + " icon_bytes=?,icon_content_type=?,icon_updated_at=now(),updated_at=now() where"
            + " client_id=?",
        bytes,
        type,
        id);
    audit.record(userId, id, "CLIENT_ICON_UPDATED", "SUCCESS");
  }

  @Transactional
  public void deleteIconForUser(String userId, String id) {
    getOwned(userId, id);
    db.update(
        "update client_metadata set"
            + " icon_bytes=null,icon_content_type=null,icon_updated_at=null,updated_at=now() where"
            + " client_id=?",
        id);
    audit.record(userId, id, "CLIENT_ICON_UPDATED", "SUCCESS");
  }

  @Transactional
  public Map<String, String> resetForUser(String userId, String id) {
    getOwned(userId, id);
    return reset(userId, id);
  }

  @Transactional
  public void statusForUser(String userId, String id, boolean enabled) {
    getOwned(userId, id);
    db.queryForObject(
        "select client_id from client_status where client_id=? for update", String.class, id);
    Boolean disabled =
        db.queryForObject(
            "select disabled_by_admin from client_metadata where client_id=?", Boolean.class, id);
    if (enabled && Boolean.TRUE.equals(disabled)) throw new ApiException(403, "APP_ADMIN_DISABLED");
    db.update("update client_status set enabled=? where client_id=?", enabled, id);
    if (!enabled) {
      var client = raw(id);
      db.update("delete from oauth2_authorization where registered_client_id=?", client.getId());
      db.update(
          "delete from oauth2_authorization_consent where registered_client_id=?", client.getId());
    }
    db.update("update client_metadata set updated_at=now() where client_id=?", id);
    audit.record(userId, id, "CLIENT_STATUS", "SUCCESS");
  }

  @Transactional
  public void deleteForUser(String userId, String id) {
    getOwned(userId, id);
    var client = raw(id);
    db.update("delete from oauth2_authorization where registered_client_id=?", client.getId());
    db.update(
        "delete from oauth2_authorization_consent where registered_client_id=?", client.getId());
    db.update("delete from client_metadata where client_id=?", id);
    db.update("delete from client_status where client_id=?", id);
    db.update("delete from oauth2_registered_client where client_id=?", id);
    audit.record(userId, id, "CLIENT_DELETED", "SUCCESS");
  }

  public Map<String, Object> accountApps(String userId) {
    var policy = settings.registration();
    var oidc =
        Map.of(
            "issuer",
            issuer,
            "discoveryUrl",
            issuer + "/.well-known/openid-configuration",
            "authorizationEndpoint",
            issuer + "/oauth2/authorize",
            "tokenEndpoint",
            issuer + "/oauth2/token",
            "userinfoEndpoint",
            issuer + "/userinfo",
            "jwksUri",
            issuer + "/oauth2/jwks");
    List<Map<String, Object>> items = listByOwner(userId);
    return Map.of(
        "items",
        items,
        "count",
        items.size(),
        "maxAllowed",
        policy.maxAppsPerUser(),
        "allowCreation",
        policy.allowUserAppCreation(),
        "oidc",
        oidc);
  }
}
