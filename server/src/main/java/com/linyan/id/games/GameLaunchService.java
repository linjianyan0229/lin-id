package com.linyan.id.games;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.linyan.id.account.Accounts;
import com.linyan.id.audit.AuditService;
import com.linyan.id.common.ApiException;
import java.net.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class GameLaunchService {
  private final JdbcTemplate db;
  private final Accounts accounts;
  private final AuditService audit;
  private final GameService games;
  private final GameCatalog catalog;
  private final SafeExternalUrlValidator guard;
  private final TransactionTemplate transaction;

  GameLaunchService(
      JdbcTemplate db,
      Accounts accounts,
      AuditService audit,
      GameService games,
      GameCatalog catalog,
      SafeExternalUrlValidator guard,
      TransactionTemplate transaction) {
    this.db = db;
    this.accounts = accounts;
    this.audit = audit;
    this.games = games;
    this.catalog = catalog;
    this.guard = guard;
    this.transaction = transaction;
  }

  private GameRecord active(String slug, boolean lock) {
    var game =
        db
            .query(
                "select * from game where slug=?" + (lock ? " for share" : ""),
                GameRecord.MAPPER,
                slug)
            .stream()
            .findFirst()
            .orElseThrow(() -> new ApiException(404, "NOT_FOUND"));
    if ("MAINTENANCE".equals(game.status())) throw new ApiException(409, "GAME_MAINTENANCE");
    if (!"ACTIVE".equals(game.status())) throw new ApiException(404, "NOT_FOUND");
    GameService.requireReady(game);
    return game;
  }

  private Map<String, Object> profile(GameRecord game, String user, String openId, boolean fresh) {
    var account = accounts.get(user);
    var result = new LinkedHashMap<String, Object>();
    result.put("openId", openId);
    result.put("nickname", account.get("nickname"));
    result.put("locale", account.get("locale"));
    result.put("isNewPlayer", fresh);
    result.put("avatar", catalog.origin + "/api/v1/avatar/" + openId);
    if (game.shareEmail()) {
      result.put("email", account.get("email"));
      result.put("emailVerified", account.get("verified"));
    }
    return result;
  }

  private void bind(String game, String user, String playerId) {
    if (playerId != null && (playerId.length() > 128 || playerId.indexOf(0) >= 0))
      throw GameProviderClient.failed();
    db.update(
        """
update player_game_account set status='BOUND',provider_player_id=coalesce(?,provider_player_id),
provisioned_at=coalesce(provisioned_at,clock_timestamp()) where user_id=? and game_id=?
""",
        playerId,
        user,
        game);
  }

  public Object launch(String user, String slug) {
    var current = active(slug, false);
    accounts.requireActive(user, current.requireVerifiedEmail());
    // Commit the mapping before calling the provider. Even a lost response must retry with the same
    // ID.
    db.update(
        """
        insert into player_game_account(user_id,game_id,player_open_id) values(?,?,?)
        on conflict (user_id,game_id) do nothing
        """,
        user,
        current.id(),
        GameService.token("pg_"));
    return transaction.execute(
        tx -> {
          var game = active(slug, true);
          if (!game.id().equals(current.id())) throw new ApiException(409, "CONFLICT");
          accounts.requireActive(user, game.requireVerifiedEmail());
          var configured = guard.validateUrl(game.launchUrl(), false);
          var row =
              db.queryForMap(
                  """
                  select player_open_id,provisioned_at from player_game_account
                  where game_id=? and user_id=? for update
                  """,
                  game.id(),
                  user);
          String open = (String) row.get("player_open_id"), launch = UUID.randomUUID().toString();
          boolean fresh = row.get("provisioned_at") == null;
          String url;
          if (game.push()) {
            var payload = profile(game, user, open, fresh);
            payload.put("event", "PLAYER_LAUNCH");
            payload.put("launchId", launch);
            var response = games.post(game, payload);
            if (response.has("launchUrl")) {
              url = response.path("launchUrl").asText("");
              try {
                if (!SafeExternalUrlValidator.sameOrigin(configured, guard.validateUrl(url, true)))
                  throw new ApiException(502, "GAME_LAUNCH_INVALID_URL");
              } catch (ApiException e) {
                throw new ApiException(502, "GAME_LAUNCH_INVALID_URL");
              }
            } else {
              String code = response.path("sessionToken").textValue();
              if (code == null || code.isBlank() || code.length() > 2048)
                throw GameProviderClient.failed();
              url =
                  game.launchUrl()
                      + "#"
                      + game.ticketParam()
                      + "="
                      + URLEncoder.encode(code, UTF_8).replace("+", "%20");
            }
            bind(game.id(), user, response.path("playerId").asText(null));
          } else {
            String ticket = GameService.token("gt_");
            db.update(
                """
insert into game_launch_ticket(ticket_hash,launch_id,game_id,user_id,player_open_id,is_new_player,expires_at)
values(?,?,?,?,?,?,clock_timestamp()+(? * interval '1 second'))
""",
                Accounts.hash(ticket),
                launch,
                game.id(),
                user,
                open,
                fresh,
                catalog.ttl);
            url =
                game.launchUrl()
                    + (configured.getRawQuery() == null ? "?" : "&")
                    + game.ticketParam()
                    + "="
                    + ticket
                    + "&ly_game="
                    + game.platformGameId()
                    + "&ly_lang="
                    + URLEncoder.encode((String) accounts.get(user).get("locale"), UTF_8);
          }
          db.update(
              """
update player_game_account set launch_count=launch_count+1,last_launched_at=clock_timestamp()
where game_id=? and user_id=?
""",
              game.id(),
              user);
          db.update(
              "insert into game_launch_log(launch_id,game_id,user_id,started_at)"
                  + " values(?,?,?,clock_timestamp())",
              launch,
              game.id(),
              user);
          audit.record(user, game.id(), "GAME_LAUNCHED", "SUCCESS");
          return new LaunchResponse(
              launch,
              slug,
              game.nameZh(),
              game.nameEn(),
              url,
              game.push() ? "S2S_PUSH" : "TICKET",
              game.frameStatus(),
              game.confirmExit(),
              game.allowModals(),
              fresh,
              open,
              catalog.ttl);
        });
  }

  record LaunchResponse(
      String launchId,
      String slug,
      String nameZh,
      String nameEn,
      String embedUrl,
      String protocol,
      String frameStatus,
      boolean confirmExit,
      boolean allowModals,
      boolean isNewPlayer,
      String playerOpenId,
      int expiresInSeconds) {}

  private GameRecord authorized(GameRecord authenticated) {
    return db
        .query(
            "select * from game where id=? and platform_secret_hash=? and status='ACTIVE' for"
                + " share",
            GameRecord.MAPPER,
            authenticated.id(),
            authenticated.platformSecretHash())
        .stream()
        .findFirst()
        .orElseThrow(() -> new ApiException(401, "GAME_PROVIDER_UNAUTHORIZED"));
  }

  @Transactional
  public Object exchangeTicket(GameRecord authenticated, String rawTicket) {
    var game = authorized(authenticated);
    if (rawTicket == null || !rawTicket.matches("gt_[A-Za-z0-9_-]{43}") || game.push())
      throw new ApiException(400, "GAME_TICKET_INVALID");
    var ticket =
        db
            .queryForList(
                """
update game_launch_ticket set used_at=clock_timestamp()
where ticket_hash=? and used_at is null and expires_at>clock_timestamp() and game_id=?
returning user_id,player_open_id,is_new_player
""",
                Accounts.hash(rawTicket),
                game.id())
            .stream()
            .findFirst()
            .orElseThrow(() -> new ApiException(400, "GAME_TICKET_INVALID"));
    String user = (String) ticket.get("user_id");
    accounts.requireActive(user, game.requireVerifiedEmail());
    bind(game.id(), user, null);
    audit.record(user, game.id(), "GAME_TICKET_EXCHANGED", "SUCCESS");
    return profile(
        game, user, (String) ticket.get("player_open_id"), (boolean) ticket.get("is_new_player"));
  }

  @Transactional
  public void ack(GameRecord authenticated, String open, String player) {
    var game = authorized(authenticated);
    GameService.confirm(
        player != null && !player.isBlank() && player.length() <= 128 && player.indexOf(0) < 0);
    if (db.update(
            """
update player_game_account set provider_player_id=?
where game_id=? and player_open_id=? and status='BOUND' and (provider_player_id is null or provider_player_id=?)
""",
            player,
            game.id(),
            open,
            player)
        == 0) throw new ApiException(404, "NOT_FOUND");
  }

  @Transactional
  public void endSession(String user, String slug, String launch, String reason) {
    GameService.confirm(Set.of("USER_EXIT", "IFRAME_ERROR", "WINDOW_CLOSED").contains(reason));
    db.update(
        """
with ended as (
  update game_launch_log set ended_at=clock_timestamp(), exit_reason=?,
  duration_seconds=least(86400,greatest(0,floor(extract(epoch from clock_timestamp()-started_at))))::int
  where launch_id=? and user_id=? and game_id=(select id from game where slug=?) and ended_at is null
  returning game_id,user_id,duration_seconds
) update player_game_account a set total_play_seconds=a.total_play_seconds+ended.duration_seconds
  from ended where ended.game_id=a.game_id and ended.user_id=a.user_id
""",
        reason,
        launch,
        user,
        slug);
  }
}
