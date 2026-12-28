package com.linyan.id.games;

import com.fasterxml.jackson.databind.JsonNode;
import com.linyan.id.audit.AuditService;
import com.linyan.id.common.ApiException;
import com.linyan.id.settings.SettingCrypto;
import jakarta.validation.constraints.*;
import java.net.URI;
import java.security.SecureRandom;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameService {
  private final JdbcTemplate db;
  private final AuditService audit;
  private final SettingCrypto crypto;
  private final PasswordEncoder passwords;
  private final GameProviderClient client;
  private final SafeExternalUrlValidator guard;
  private final GameCatalog catalog;
  private final GameMediaService media;
  private final String dummyHash;
  private static final SecureRandom RANDOM = new SecureRandom();

  GameService(
      JdbcTemplate db,
      AuditService audit,
      SettingCrypto crypto,
      PasswordEncoder passwords,
      GameProviderClient client,
      SafeExternalUrlValidator guard,
      GameCatalog catalog,
      GameMediaService media) {
    this.db = db;
    this.audit = audit;
    this.crypto = crypto;
    this.passwords = passwords;
    this.client = client;
    this.guard = guard;
    this.catalog = catalog;
    this.media = media;
    dummyHash = passwords.encode(token("lg_sec_"));
  }

  static String token(String prefix) {
    byte[] bytes = new byte[32];
    RANDOM.nextBytes(bytes);
    return prefix + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  private String platformId() {
    var id = new StringBuilder("ly_game_");
    for (int i = 0; i < 16; i++)
      id.append("abcdefghijklmnopqrstuvwxyz234567".charAt(RANDOM.nextInt(32)));
    return id.toString();
  }

  public record Input(
      @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{1,64}") String slug,
      @NotBlank @Size(max = 120) String nameZh,
      @NotBlank @Size(max = 120) String nameEn,
      @Size(max = 400) String summaryZh,
      @Size(max = 400) String summaryEn,
      String iconUrl,
      String coverUrl,
      @Pattern(regexp = "RPG|SLG|ACTION|CASUAL|CARD|SANDBOX|OTHER") String category,
      boolean featured,
      Integer sortOrder,
      String launchUrl,
      String authEndpointUrl,
      @Pattern(regexp = "HMAC_SHA256|BEARER_KEY") String authMode,
      @Size(max = 1024) String providerKey,
      @Size(max = 100) String oidcClientId,
      boolean shareEmail,
      Boolean requireVerifiedEmail,
      @Pattern(regexp = "[a-zA-Z_][a-zA-Z0-9_]{0,31}") String ticketParam,
      Boolean confirmExit,
      boolean allowModals,
      boolean confirmed) {}

  static void confirm(boolean value) {
    if (!value) throw new ApiException(400, "VALIDATION_ERROR");
  }

  private GameRecord locked(String id) {
    return db.query("select * from game where id=? for update", GameRecord.MAPPER, id).stream()
        .findFirst()
        .orElseThrow(() -> new ApiException(404, "NOT_FOUND"));
  }

  private URI checkUrl(String url) {
    var uri = guard.validateUrl(url, false);
    if (SafeExternalUrlValidator.sameOrigin(URI.create(catalog.origin), uri))
      throw new ApiException(400, "GAME_URL_INVALID");
    return uri;
  }

  @Transactional
  public Map<String, Object> save(String actor, String id, Input in) {
    confirm(in.confirmed);
    var launch = checkUrl(in.launchUrl);
    String endpoint =
        in.authEndpointUrl == null || in.authEndpointUrl.isBlank() ? null : in.authEndpointUrl;
    if (endpoint != null) checkUrl(endpoint);
    String param = Objects.toString(in.ticketParam, "ly_ticket");
    Set<String> reserved = Set.of("ly_game", "ly_lang");
    confirm(!reserved.contains(param));
    for (String pair : Objects.toString(launch.getQuery(), "").split("&")) {
      String name = pair.split("=", 2)[0];
      if (name.equals(param) || reserved.contains(name))
        throw new ApiException(400, "GAME_URL_INVALID");
    }
    String mode = Objects.toString(in.authMode, "HMAC_SHA256");
    GameRecord old = id == null ? null : locked(id);
    boolean replace = in.providerKey != null && !in.providerKey.isBlank();
    confirm(replace || old != null);
    String key = replace ? in.providerKey : crypto.decrypt(old.providerKeyEnc());
    confirm(key.length() >= 5 && (!"BEARER_KEY".equals(mode) || key.matches("[!-~]+")));
    boolean changed =
        old != null
            && (replace
                || !old.launchUrl().equals(in.launchUrl)
                || !Objects.equals(old.authEndpointUrl(), endpoint)
                || !old.authMode().equals(mode)
                || !old.ticketParam().equals(param)
                || !old.slug().equals(in.slug));
    var args =
        new ArrayList<Object>(
            Arrays.asList(
                in.slug,
                in.nameZh.strip(),
                in.nameEn.strip(),
                Objects.toString(in.summaryZh, ""),
                Objects.toString(in.summaryEn, ""),
                Objects.toString(in.category, "OTHER"),
                in.featured,
                in.sortOrder == null ? 100 : in.sortOrder,
                in.launchUrl,
                endpoint,
                mode,
                replace ? crypto.encrypt(key) : old.providerKeyEnc(),
                in.oidcClientId,
                in.shareEmail,
                !Boolean.FALSE.equals(in.requireVerifiedEmail),
                param,
                !Boolean.FALSE.equals(in.confirmExit),
                in.allowModals));
    String secret = null;
    try {
      if (old == null) {
        id = UUID.randomUUID().toString();
        secret = token("lg_sec_");
        Collections.addAll(args, id, platformId(), passwords.encode(secret), actor);
        db.update(
            """
insert into game(slug,name_zh,name_en,summary_zh,summary_en,category,featured,sort_order,launch_url,
  auth_endpoint_url,auth_mode,provider_key_enc,oidc_client_id,share_email,require_verified_email,
  ticket_param,confirm_exit,allow_modals,id,platform_game_id,platform_secret_hash,created_by,status)
values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,'PENDING_VERIFY')
""",
            args.toArray());
      } else {
        args.add(id);
        db.update(
            """
update game set slug=?,name_zh=?,name_en=?,summary_zh=?,summary_en=?,category=?,featured=?,sort_order=?,
launch_url=?,auth_endpoint_url=?,auth_mode=?,provider_key_enc=?,oidc_client_id=?,share_email=?,
require_verified_email=?,ticket_param=?,confirm_exit=?,allow_modals=?,updated_at=clock_timestamp() where id=?
""",
            args.toArray());
        if (changed)
          db.update(
              """
update game set handshake_status='UNVERIFIED',frame_status='UNKNOWN',verified_at=null,
last_check_error=null,status='PENDING_VERIFY',provider_verified_at=null where id=?
""",
              id);
        if (changed || old.shareEmail() != in.shareEmail) revokeTickets(id);
      }
    } catch (DuplicateKeyException e) {
      throw new ApiException(409, "GAME_SLUG_IN_USE");
    }
    String previousSlug = old == null ? null : old.slug();
    media.updateUrl(actor, id, "icon", in.iconUrl, previousSlug);
    media.updateUrl(actor, id, "cover", in.coverUrl, previousSlug);
    audit.record(actor, id, old == null ? "GAME_CREATED" : "GAME_UPDATED", "SUCCESS");
    var result = catalog.detail(null, id, true);
    return old == null ? Map.of("game", result, "platformSecret", secret) : result;
  }

  private void revokeTickets(String id) {
    db.update("delete from game_launch_ticket where game_id=? and used_at is null", id);
  }

  @Transactional
  public Map<String, String> rotate(String actor, String id) {
    locked(id);
    String secret = token("lg_sec_");
    db.update(
        """
update game set platform_secret_hash=?,provider_verified_at=null,updated_at=clock_timestamp(),
status=case when status in ('ACTIVE','MAINTENANCE') then 'PENDING_VERIFY' else status end where id=?
""",
        passwords.encode(secret),
        id);
    revokeTickets(id);
    audit.record(actor, id, "GAME_SECRET_RESET", "SUCCESS");
    return Map.of("platformSecret", secret);
  }

  JsonNode post(GameRecord game, Map<String, Object> payload) {
    return client.postSigned(game, crypto.decrypt(game.providerKeyEnc()), payload);
  }

  @Transactional
  public Map<String, Object> verifyIntegration(String actor, String id) {
    var game = locked(id);
    String frame = "UNKNOWN", error = null;
    boolean ready = false;
    try {
      frame = client.probeFramePolicy(checkUrl(game.launchUrl()));
      if (game.push()) post(game, Map.of("event", "HANDSHAKE"));
      ready = game.push() || !"UNKNOWN".equals(frame);
      if (!frame.equals("ALLOWED"))
        error = frame.equals("BLOCKED") ? "GAME_FRAME_BLOCKED" : "GAME_NOT_VERIFIED";
    } catch (ApiException e) {
      error = e.code;
    }
    db.update(
        """
update game set frame_status=?,handshake_status=?,last_check_error=?,verified_at=clock_timestamp(),
updated_at=clock_timestamp() where id=?
""",
        frame,
        ready ? "READY" : "FAILED",
        error,
        id);
    audit.record(actor, id, "GAME_VERIFIED", error == null ? "SUCCESS" : "FAILURE");
    return catalog.detail(null, id, true);
  }

  static void requireReady(GameRecord game) {
    if ("BLOCKED".equals(game.frameStatus())) throw new ApiException(409, "GAME_FRAME_BLOCKED");
    if (!"ALLOWED".equals(game.frameStatus())
        || !"READY".equals(game.handshakeStatus())
        || game.providerVerifiedAt() == null) throw new ApiException(409, "GAME_NOT_VERIFIED");
  }

  @Transactional
  public Map<String, Object> updateStatus(String actor, String id, String status) {
    confirm(
        status != null
            && Set.of("ACTIVE", "DISABLED", "MAINTENANCE", "DRAFT", "PENDING_VERIFY")
                .contains(status));
    var game = locked(id);
    if ("ACTIVE".equals(status)) requireReady(game);
    else revokeTickets(id);
    db.update("update game set status=?,updated_at=clock_timestamp() where id=?", status, id);
    audit.record(actor, id, "GAME_STATUS", "SUCCESS");
    return catalog.detail(null, id, true);
  }

  @Transactional
  public void delete(String actor, String id) {
    if ("ACTIVE".equals(locked(id).status())) throw new ApiException(409, "CONFLICT");
    db.update("delete from game where id=?", id);
    audit.record(actor, id, "GAME_DELETED", "SUCCESS");
  }

  GameRecord authenticateProvider(String gameId, String secret) {
    var game =
        db.query("select * from game where platform_game_id=?", GameRecord.MAPPER, gameId).stream()
            .findFirst()
            .orElse(null);
    boolean valid =
        passwords.matches(
            secret.matches("lg_sec_[A-Za-z0-9_-]{43}") ? secret : "invalid",
            game == null ? dummyHash : game.platformSecretHash());
    if (!valid || game == null || "DISABLED".equals(game.status())) {
      org.slf4j.LoggerFactory.getLogger(GameService.class)
          .warn("Game provider authentication failed");
      throw new ApiException(401, "GAME_PROVIDER_UNAUTHORIZED");
    }
    return game;
  }

  @Transactional
  public Map<String, Object> verifyProvider(GameRecord game) {
    var rows =
        db.queryForList(
            """
update game set provider_verified_at=clock_timestamp() where id=? and platform_secret_hash=? and status<>'DISABLED'
returning true ok,platform_game_id "platformGameId",slug,status,handshake_status "handshakeStatus",
frame_status "frameStatus",verified_at "verifiedAt",provider_verified_at "providerVerifiedAt"
""",
            game.id(),
            game.platformSecretHash());
    if (rows.isEmpty()) throw new ApiException(401, "GAME_PROVIDER_UNAUTHORIZED");
    audit.record(null, game.id(), "GAME_PROVIDER_VERIFIED", "SUCCESS");
    return rows.get(0);
  }
}
