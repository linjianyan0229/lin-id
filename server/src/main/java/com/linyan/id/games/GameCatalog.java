package com.linyan.id.games;

import com.linyan.id.common.ApiException;
import com.linyan.id.settings.SettingCrypto;
import java.sql.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class GameCatalog {
  private final JdbcTemplate db;
  private final SettingCrypto crypto;
  final String origin;
  final String issuer;
  final int ttl;

  GameCatalog(
      JdbcTemplate db,
      SettingCrypto crypto,
      @Value("${id.origin}") String origin,
      @Value("${id.issuer}") String issuer,
      @Value("${id.games.ticket-ttl-seconds}") int ttl) {
    this.db = db;
    this.crypto = crypto;
    this.origin = origin.replaceFirst("/$", "");
    this.issuer = issuer;
    if (ttl < 1 || ttl > 60)
      throw new IllegalArgumentException("Game ticket TTL must be 1..60 seconds");
    this.ttl = ttl;
  }

  Map<String, Object> docsMeta() {
    String base = origin + "/api/v1/games/";
    var rows =
        db.queryForList(
            """
select id,slug,name_zh "nameZh",name_en "nameEn",platform_game_id "platformGameId",
auth_mode "authMode",ticket_param "ticketParam",launch_url "launchUrl",share_email "shareEmail"
from game order by name_en,id
""");
    return Map.of(
        "issuer",
        issuer,
        "origin",
        origin,
        "verifyEndpoint",
        base + "provider/verify",
        "exchangeEndpoint",
        base + "tickets/exchange",
        "ackEndpoint",
        base + "players/ack",
        "ticketTtlSeconds",
        ttl,
        "games",
        rows);
  }

  private static final String SELECT =
      """
      select g.*, a.status binding_status,a.player_open_id,a.launch_count,a.total_play_seconds,
      a.last_launched_at, icon.updated_at icon_time, cover.updated_at cover_time,
      icon.external_url icon_url, cover.external_url cover_url
      from game g left join player_game_account a on a.game_id=g.id and a.user_id=?
      left join game_media icon on icon.game_id=g.id and icon.kind='ICON'
      left join game_media cover on cover.game_id=g.id and cover.kind='COVER'
      where
      """;
  private static final String VISIBLE = "g.status in ('ACTIVE','MAINTENANCE')";
  private static final String ORDER =
      " order by g.featured desc,g.sort_order,g.updated_at desc,g.id";

  private Map<String, Object> present(ResultSet r, boolean admin, boolean detail)
      throws SQLException {
    var out = new LinkedHashMap<String, Object>();
    for (String field :
        List.of(
            "slug",
            "name_zh",
            "name_en",
            "summary_zh",
            "summary_en",
            "category",
            "status",
            "featured",
            "share_email",
            "require_verified_email",
            "confirm_exit",
            "frame_status")) out.put(camel(field), r.getObject(field));
    for (String kind : List.of("icon", "cover")) {
      var time = r.getTimestamp(kind + "_time");
      var external = r.getString(kind + "_url");
      if (external != null) out.put(kind + "Url", external);
      else if (time != null)
        out.put(
            kind + "Url",
            "/api/v1/games/" + r.getString("slug") + "/media/" + kind + "?v=" + time.getTime());
    }
    if (admin) {
      for (String field :
          List.of(
              "id",
              "platform_game_id",
              "handshake_status",
              "provider_verified_at",
              "verified_at",
              "last_check_error",
              "sort_order",
              "auth_mode",
              "launch_url",
              "auth_endpoint_url",
              "ticket_param",
              "allow_modals",
              "oidc_client_id")) out.put(camel(field), r.getObject(field));
      out.put("protocol", r.getString("auth_endpoint_url") == null ? "TICKET" : "S2S_PUSH");
      if (detail) {
        String key = crypto.decrypt(r.getString("provider_key_enc"));
        out.put("hasProviderKey", true);
        out.put(
            "providerKeyMask", "••••" + (key.length() > 4 ? key.substring(key.length() - 4) : ""));
      }
    } else if (r.getString("binding_status") != null) {
      var binding = new LinkedHashMap<String, Object>();
      binding.put("status", r.getString("binding_status"));
      for (String field :
          List.of("player_open_id", "launch_count", "total_play_seconds", "last_launched_at"))
        binding.put(camel(field), r.getObject(field));
      out.put("binding", binding);
    }
    return out;
  }

  private static String camel(String field) {
    var parts = field.split("_");
    var key = new StringBuilder(parts[0]);
    for (int i = 1; i < parts.length; i++)
      key.append(Character.toUpperCase(parts[i].charAt(0))).append(parts[i].substring(1));
    return key.toString();
  }

  Map<String, Object> detail(String user, String key, boolean admin) {
    var rows =
        db.query(
            SELECT + (admin ? "g.id=?" : VISIBLE + " and g.slug=?"),
            (r, i) -> present(r, admin, true),
            user,
            key);
    return rows.stream().findFirst().orElseThrow(() -> new ApiException(404, "NOT_FOUND"));
  }

  Map<String, Object> list(
      String user, boolean admin, String filter, String q, int page, int size) {
    if (page < 1 || size < 1 || size > 100 || q.length() > 120)
      throw new ApiException(400, "VALIDATION_ERROR");
    String where = admin ? "true" : VISIBLE;
    var args = new ArrayList<Object>();
    if (!filter.isBlank() && !"ALL".equals(filter)) {
      where += admin ? " and g.status=?" : " and g.category=?";
      args.add(filter);
    }
    if (!q.isBlank()) {
      where += " and strpos(lower(concat_ws(' ',g.name_zh,g.name_en,g.slug)),lower(?))>0";
      args.add(q.strip());
    }
    var result = new LinkedHashMap<String, Object>();
    result.put(
        "total",
        db.queryForObject(
            "select count(*) from game g where " + where, Long.class, args.toArray()));
    args.add(0, user);
    args.add(size);
    args.add((long) (page - 1) * size);
    result.put("page", page);
    result.put("size", size);
    result.put(
        "items",
        db.query(
            SELECT + where + ORDER + " limit ? offset ?",
            (r, i) -> present(r, admin, false),
            args.toArray()));
    if (!admin)
      result.put(
          "recent",
          user == null
              ? List.of()
              : db.query(
                  SELECT
                      + VISIBLE
                      + " and a.last_launched_at is not null order by a.last_launched_at desc limit"
                      + " 8",
                  (r, i) -> present(r, false, false),
                  user));
    return result;
  }
}
