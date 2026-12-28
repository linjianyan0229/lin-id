package com.linyan.id;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.*;
import com.linyan.id.account.Accounts;
import com.linyan.id.common.*;
import com.linyan.id.games.SafeExternalUrlValidator;
import com.linyan.id.notification.MailService;
import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:postgresql://127.0.0.1:5432/linyan_test",
      "id.key-path=../.local/test-signing.jwk",
      "id.games.allow-local-targets=true",
      "id.origin=http://127.0.0.1:5173",
      "id.issuer=http://127.0.0.1:5173"
    })
@AutoConfigureMockMvc
class GamePlatformTest {
  @Autowired JdbcTemplate db;
  @Autowired Accounts accounts;
  @Autowired ObjectMapper json;
  @Autowired MockMvc mvc;
  @Autowired PasswordEncoder passwords;
  @MockitoBean MailService mail;
  static final String ADMIN = "/api/v1/admin/games",
      PUBLIC = "/api/v1/games",
      KEY = "demo-secret-provider-4321";
  static final Map<String, Boolean> CONFIRM = Map.of("confirmed", true);
  String userId, base;
  HttpServer server;
  volatile String frame = "allow", response = "normal";
  volatile boolean bearer;
  volatile JsonNode event;
  List<String> gameIds = new ArrayList<>();

  record Game(String id, String slug, String platformId, String secret) {
    String admin() {
      return ADMIN + "/" + id;
    }

    String path() {
      return PUBLIC + "/" + slug;
    }
  }

  @BeforeEach
  void setup() throws Exception {
    userId = UUID.randomUUID().toString();
    db.update("insert into id_user(id,nickname) values(?,'Player')", userId);
    db.update(
        "insert into identity_email(user_id,normalized,verified) values(?,?,true)",
        userId,
        userId + "@example.test");
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    base = "http://127.0.0.1:" + server.getAddress().getPort();
    server.createContext(
        "/game",
        x -> {
          if (frame.equals("deny")) x.getResponseHeaders().set("X-Frame-Options", "DENY");
          x.getResponseHeaders()
              .set(
                  "Content-Security-Policy",
                  "default-src 'self'; frame-ancestors "
                      + (frame.equals("csp") ? "'none'" : "http://127.0.0.1:5173"));
          x.sendResponseHeaders(
              frame.equals("fallback") && x.getRequestMethod().equals("HEAD") ? 405 : 200, -1);
          x.close();
        });
    server.createContext(
        "/auth",
        x -> {
          try {
            byte[] raw = x.getRequestBody().readAllBytes();
            var headers = x.getRequestHeaders();
            event = json.readTree(raw);
            String ts = headers.getFirst("X-Linyan-Timestamp"),
                nonce = headers.getFirst("X-Linyan-Nonce");
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(KEY.getBytes(UTF_8), "HmacSHA256"));
            mac.update((ts + "." + nonce + ".").getBytes(UTF_8));
            String expected = "v1=" + HexFormat.of().formatHex(mac.doFinal(raw));
            boolean valid =
                bearer
                    ? ("Bearer " + KEY).equals(headers.getFirst("Authorization"))
                    : expected.equals(headers.getFirst("X-Linyan-Signature"))
                        && !headers.containsKey("Authorization");
            if (!valid
                || nonce == null
                || !ts.equals(event.path("timestamp").asText())
                || !event.path("gameId").asText().equals(headers.getFirst("X-Linyan-Game-Id"))) {
              x.sendResponseHeaders(401, -1);
              return;
            }
            Map<String, Object> body = new HashMap<>(Map.of("ok", true));
            if (event.path("event").asText().equals("PLAYER_LAUNCH")) {
              body.put("playerId", "role-1");
              if (response.equals("token")) body.put("sessionToken", "a+b /#");
              else
                body.put(
                    "launchUrl",
                    response.equals("foreign")
                        ? "http://127.0.0.1:1/game"
                        : base + "/game?code=once");
            }
            byte[] bytes = response.equals("big") ? new byte[65537] : json.writeValueAsBytes(body);
            if (response.equals("redirect")) x.getResponseHeaders().set("Location", base + "/game");
            x.sendResponseHeaders(response.equals("redirect") ? 302 : 200, bytes.length);
            x.getResponseBody().write(bytes);
          } catch (Exception e) {
            throw new java.io.IOException(e);
          } finally {
            x.close();
          }
        });
    server.start();
  }

  @AfterEach
  void cleanup() {
    if (server != null) server.stop(0);
    db.update(
        "delete from audit_event where actor=? or target in (select id from game where"
            + " created_by=?)",
        userId,
        userId);
    for (String id : gameIds)
      db.update("delete from rate_limit where bucket like 'game:%:id:'||?", Accounts.hash(id));
    db.update(
        "delete from rate_limit where bucket=? or bucket like 'game:%:ip:'||?",
        "game-launch:" + userId, userId);
    db.update("delete from game where created_by=?", userId);
    db.update("delete from identity_email where user_id=?", userId);
    db.update("delete from id_user where id=?", userId);
  }

  MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder r) {
    return r.with(user(userId).roles("ADMIN")).with(csrf());
  }

  ResultActions send(MockHttpServletRequestBuilder r, Object body) throws Exception {
    return mvc.perform(r.contentType("application/json").content(json.writeValueAsBytes(body)));
  }

  JsonNode read(ResultActions a) throws Exception {
    return json.readTree(
        a.andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsByteArray());
  }

  Map<String, Object> config(String slug, boolean push) {
    var body =
        new HashMap<String, Object>(
            Map.of(
                "slug",
                slug,
                "nameZh",
                "青瓷",
                "nameEn",
                "Jade",
                "launchUrl",
                base + "/game?from=id",
                "providerKey",
                KEY,
                "confirmed",
                true,
                "ticketParam",
                "entry",
                "authMode",
                bearer ? "BEARER_KEY" : "HMAC_SHA256"));
    if (push) body.put("authEndpointUrl", base + "/auth");
    return body;
  }

  Game create(boolean push) throws Exception {
    String slug = "p4-" + UUID.randomUUID();
    var result = read(send(admin(post(ADMIN)), config(slug, push)).andExpect(status().isCreated()));
    assertThat(result.toString()).doesNotContain(KEY, "platformSecretHash", "providerKeyEnc");
    var game = result.get("game");
    var g =
        new Game(
            game.get("id").asText(),
            slug,
            game.get("platformGameId").asText(),
            result.get("platformSecret").asText());
    gameIds.add(g.platformId);
    return g;
  }

  MockHttpServletRequestBuilder machine(Game g, String path) {
    return post(PUBLIC + path)
        .header("X-Linyan-Game-Id", g.platformId)
        .header("X-Linyan-Platform-Secret", g.secret)
        .with(
            r -> {
              r.setRemoteAddr(userId);
              return r;
            });
  }

  ResultActions change(Game g, String status) throws Exception {
    return send(admin(patch(g.admin() + "/status")), Map.of("confirmed", true, "status", status));
  }

  JsonNode probe(Game g) throws Exception {
    return read(send(admin(post(g.admin() + "/verify")), CONFIRM));
  }

  void publish(Game g) throws Exception {
    read(mvc.perform(machine(g, "/provider/verify")));
    assertThat(probe(g).path("handshakeStatus").asText()).isEqualTo("READY");
    read(change(g, "ACTIVE"));
  }

  ResultActions launch(Game g) throws Exception {
    return mvc.perform(post(g.path() + "/launch").with(user(userId)).with(csrf()));
  }

  String ticket(JsonNode response) {
    return Arrays.stream(URI.create(response.get("embedUrl").asText()).getQuery().split("&"))
        .filter(p -> p.startsWith("entry="))
        .findFirst()
        .orElseThrow()
        .substring(6);
  }

  ResultActions redeem(Game g, String ticket) throws Exception {
    return send(machine(g, "/tickets/exchange"), Map.of("ticket", ticket));
  }

  @Test
  void productionAndUrlPolicy() {
    var guard = new SafeExternalUrlValidator(false);
    for (String url :
        List.of(
            "http://example.com",
            "https://127.0.0.1",
            "https://10.1.1.1",
            "https://169.254.169.254",
            "https://[fc00::1]",
            "https://[::1]",
            "https://u:p@example.com",
            "https://192.168.0.1",
            "file:///tmp/test"))
      assertThatThrownBy(() -> guard.validateUrl(url, false))
          .isInstanceOf(ApiException.class)
          .hasMessage("GAME_URL_INVALID");
    assertThat(
            SafeExternalUrlValidator.sameOrigin(
                URI.create("https://EXAMPLE.com"), URI.create("https://example.com:443/a")))
        .isTrue();
    assertThat(
            SafeExternalUrlValidator.sameOrigin(
                URI.create("http://example.com"), URI.create("https://example.com")))
        .isFalse();
    var checks =
        new ProductionChecks("https://id.example.com", "https://id.example.com", "test", "test");
    org.springframework.test.util.ReflectionTestUtils.setField(checks, "allowLocalTargets", true);
    assertThatThrownBy(checks::afterPropertiesSet).hasMessageContaining("ID_GAMES_ALLOW_LOCAL");
  }

  @Test
  void credentialsAccessAndPublicationGates() throws Exception {
    var g = create(true);
    var row = db.queryForMap("select * from game where id=?", g.id);
    assertThat(row.get("provider_key_enc").toString()).startsWith("enc:v1:").doesNotContain(KEY);
    String hash = row.get("platform_secret_hash").toString();
    assertThat(hash).startsWith("{bcrypt}");
    assertThat(passwords.matches(g.secret, hash)).isTrue();
    assertThat(read(mvc.perform(admin(get(g.admin())))).toString())
        .contains("••••4321")
        .doesNotContain(KEY, g.secret);
    for (String path : List.of(ADMIN, ADMIN + "/docs-meta"))
      mvc.perform(get(path).with(user(userId))).andExpect(status().isForbidden());
    var meta = read(mvc.perform(admin(get(ADMIN + "/docs-meta"))));
    assertThat(meta.path("issuer").asText()).isEqualTo("http://127.0.0.1:5173");
    assertThat(meta.toString())
        .contains(g.platformId)
        .doesNotContain(KEY, g.secret, "providerKey", "platformSecret", "authEndpointUrl");
    mvc.perform(get(g.path())).andExpect(status().isNotFound());
    change(g, "ACTIVE")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("GAME_NOT_VERIFIED"));
    frame = "deny";
    assertThat(probe(g).path("frameStatus").asText()).isEqualTo("BLOCKED");
    change(g, "ACTIVE")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("GAME_FRAME_BLOCKED"));
    frame = "csp";
    assertThat(probe(g).path("frameStatus").asText()).isEqualTo("BLOCKED");
    frame = "fallback";
    probe(g);
    change(g, "ACTIVE").andExpect(status().isConflict());
    String basic =
        Base64.getEncoder().encodeToString((g.platformId + ":" + g.secret).getBytes(UTF_8));
    read(mvc.perform(post(PUBLIC + "/provider/verify").header("Authorization", "Basic " + basic)));
    read(change(g, "ACTIVE"));
    var edit = config(g.slug, true);
    edit.put("providerKey", "");
    edit.put("nameZh", "新游戏");
    assertThat(read(send(admin(put(g.admin())), edit)).get("status").asText()).isEqualTo("ACTIVE");
    assertThat(
            db.queryForObject("select provider_key_enc from game where id=?", String.class, g.id))
        .isEqualTo(row.get("provider_key_enc"));
    String next =
        read(send(admin(post(g.admin() + "/secret")), CONFIRM)).get("platformSecret").asText();
    assertThat(next).isNotEqualTo(g.secret);
    mvc.perform(machine(g, "/provider/verify"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("GAME_PROVIDER_UNAUTHORIZED"));
    change(g, "ACTIVE").andExpect(status().isConflict());
    edit.put("providerKey", "another-provider-key");
    assertThat(read(send(admin(put(g.admin())), edit)).get("handshakeStatus").asText())
        .isEqualTo("UNVERIFIED");
    assertThat(read(mvc.perform(admin(get(g.admin())))).toString()).doesNotContain(next, g.secret);
  }

  @Test
  void signedLaunchAndIdempotentEnd() throws Exception {
    var g = create(true);
    publish(g);
    assertThat(event.path("event").asText()).isEqualTo("HANDSHAKE");
    for (String path :
        List.of(g.path() + "/launch", g.path() + "/sessions/a/end", PUBLIC + "/provider/launch"))
      mvc.perform(post(path).with(user(userId))).andExpect(status().isForbidden());
    mvc.perform(post(g.path() + "/launch").with(csrf())).andExpect(status().isUnauthorized());
    var first = read(launch(g));
    assertThat(event.path("event").asText()).isEqualTo("PLAYER_LAUNCH");
    assertThat(event.path("isNewPlayer").asBoolean()).isTrue();
    assertThat(event.toString()).doesNotContain("email", userId);
    assertThat(first.get("playerOpenId")).isEqualTo(event.get("openId"));
    var second = read(launch(g));
    assertThat(event.path("isNewPlayer").asBoolean()).isFalse();
    assertThat(second.get("playerOpenId")).isEqualTo(first.get("playerOpenId"));
    response = "foreign";
    launch(g)
        .andExpect(status().isBadGateway())
        .andExpect(jsonPath("$.code").value("GAME_LAUNCH_INVALID_URL"));
    String id = first.path("launchId").asText();
    db.update(
        "update game_launch_log set started_at=now()-interval '2 days' where launch_id=?", id);
    for (int i = 0; i < 2; i++)
      send(
              post(g.path() + "/sessions/" + id + "/end").with(user(userId)).with(csrf()),
              Map.of("reason", "USER_EXIT"))
          .andExpect(status().isNoContent());
    var detail = read(mvc.perform(get(g.path()).with(user(userId))));
    assertThat(detail.path("binding").path("totalPlaySeconds").asInt()).isEqualTo(86400);
    assertThat(detail.path("binding").path("launchCount").asInt()).isEqualTo(2);
    assertThat(detail.toString())
        .doesNotContain("authEndpointUrl", "launchUrl", "providerKey", "platformSecret");
    read(change(g, "MAINTENANCE"));
    launch(g)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("GAME_MAINTENANCE"));
  }

  @Test
  void bearerFragmentAndBoundedHttp() throws Exception {
    bearer = true;
    var g = create(true);
    for (String value : List.of("big", "redirect")) {
      response = value;
      assertThat(probe(g).path("handshakeStatus").asText()).isEqualTo("FAILED");
    }
    response = "token";
    publish(g);
    assertThat(read(launch(g)).get("embedUrl").asText()).endsWith("#entry=a%2Bb%20%2F%23");
  }

  @Test
  void atomicExchangeIsolationAndAck() throws Exception {
    var g = create(false);
    var other = create(false);
    publish(g);
    publish(other);
    var first = read(launch(g));
    String code = ticket(first);
    assertThat(first.get("playerOpenId")).isNotEqualTo(read(launch(other)).get("playerOpenId"));
    assertThat(
            db.queryForObject(
                "select ticket_hash from game_launch_ticket where game_id=?", String.class, g.id))
        .isEqualTo(Accounts.hash(code));
    redeem(other, code).andExpect(status().isBadRequest());
    redeem(new Game(g.id, g.slug, g.platformId, "bad"), code).andExpect(status().isUnauthorized());
    var pool = Executors.newFixedThreadPool(2);
    try {
      Callable<org.springframework.mock.web.MockHttpServletResponse> call =
          () -> redeem(g, code).andReturn().getResponse();
      var a = pool.submit(call);
      var b = pool.submit(call);
      var results = List.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS));
      assertThat(results.stream().map(r -> r.getStatus())).containsExactlyInAnyOrder(200, 400);
      String successful =
          results.stream()
              .filter(r -> r.getStatus() == 200)
              .findFirst()
              .orElseThrow()
              .getContentAsString();
      assertThat(successful)
          .contains(first.get("playerOpenId").asText(), "Player")
          .doesNotContain("email", userId);
    } finally {
      pool.shutdownNow();
    }
    redeem(g, code)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("GAME_TICKET_INVALID"));
    read(
        send(
            machine(g, "/players/ack"),
            Map.of("openId", first.get("playerOpenId").asText(), "providerPlayerId", "42")));
    var again = read(launch(g));
    assertThat(again.get("isNewPlayer").asBoolean()).isFalse();
    db.update("update game_launch_ticket set expires_at=now() where game_id=?", g.id);
    redeem(g, ticket(again)).andExpect(status().isBadRequest());
  }

  @Test
  void mediaUrlsOnCreateAndEditAreIndependentAndPreservePublication() throws Exception {
    String slug = "media-" + UUID.randomUUID();
    String icon = "https://127.0.0.1/i.webp?size=64&v=3";
    String cover = "https://127.0.0.1/cover.jpg";
    var body = config(slug, false);
    body.put("iconUrl", "  " + icon + " ");
    body.put("coverUrl", cover);
    var result = read(send(admin(post(ADMIN)), body));
    var created = result.get("game");
    var g =
        new Game(
            created.get("id").asText(),
            slug,
            created.get("platformGameId").asText(),
            result.get("platformSecret").asText());
    gameIds.add(g.platformId);
    assertThat(created.path("iconUrl").asText()).isEqualTo(icon);
    publish(g);
    mvc.perform(get(PUBLIC).param("q", slug))
        .andExpect(jsonPath("$.items[0].iconUrl").value(icon))
        .andExpect(jsonPath("$.items[0].coverUrl").value(cover));
    mvc.perform(get(g.path() + "/media/cover")).andExpect(status().isNotFound());

    body.remove("providerKey");
    body.remove("iconUrl");
    body.put("coverUrl", cover + "?v=2");
    send(admin(put(g.admin())), body)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACTIVE"))
        .andExpect(jsonPath("$.iconUrl").value(icon))
        .andExpect(jsonPath("$.coverUrl").value(cover + "?v=2"));

    body.put("iconUrl", "");
    for (String url :
        List.of(
            "javascript:alert(1)",
            "data:image/png;base64,abc",
            "http://127.0.0.1/test",
            "https://user:password@127.0.0.1/i.png",
            "https://127.0.0.1/i.png#test",
            "https://192.168.0.1/test",
            "https://127.0.0.1/" + "a".repeat(2048))) {
      body.put("coverUrl", url);
      send(admin(put(g.admin())), body)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("GAME_MEDIA_URL_INVALID"));
    }
    mvc.perform(get(g.path()))
        .andExpect(jsonPath("$.iconUrl").value(icon))
        .andExpect(jsonPath("$.coverUrl").value(cover + "?v=2"));
    body.remove("coverUrl");
    send(admin(put(g.admin())), body)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.iconUrl").doesNotExist())
        .andExpect(jsonPath("$.coverUrl").value(cover + "?v=2"));
    mvc.perform(admin(delete(g.admin() + "/media/cover").param("confirmed", "true")))
        .andExpect(status().isNoContent());
    mvc.perform(get(g.path())).andExpect(jsonPath("$.coverUrl").doesNotExist());
  }

  @Test
  void mediaAndRateLimits() throws Exception {
    var g = create(false);
    for (byte[] body : List.of("<svg/>".getBytes(UTF_8), new byte[2097153])) {
      mvc.perform(
              admin(
                  multipart(g.admin() + "/media/cover")
                      .file("file", body)
                      .param("confirmed", "true")))
          .andExpect(status().isBadRequest())
          .andExpect(
              jsonPath("$.code")
                  .value(body.length > 100 ? "GAME_COVER_TOO_LARGE" : "GAME_MEDIA_INVALID"));
    }
    var image = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB), "png", image);
    read(
        mvc.perform(
            admin(
                multipart(g.admin() + "/media/icon")
                    .file("file", image.toByteArray())
                    .param("confirmed", "true"))));
    publish(g);
    mvc.perform(get(g.path() + "/media/icon"))
        .andExpect(status().isOk())
        .andExpect(content().bytes(image.toByteArray()))
        .andExpect(header().string("Content-Security-Policy", "default-src 'none'"))
        .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    var body = config(g.slug, false);
    body.remove("providerKey");
    String upload = read(mvc.perform(get(g.path()))).get("iconUrl").asText();
    body.put("iconUrl", upload);
    send(admin(put(g.admin())), body)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.iconUrl").value(upload));
    body.put("iconUrl", "https://127.0.0.1/icon.png");
    send(admin(put(g.admin())), body)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.iconUrl").value(body.get("iconUrl")));
    mvc.perform(get(g.path() + "/media/icon")).andExpect(status().isNotFound());
    mvc.perform(
            admin(
                multipart(g.admin() + "/media/icon")
                    .file("file", image.toByteArray())
                    .param("confirmed", "true")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.iconUrl").value(org.hamcrest.Matchers.startsWith(g.path() + "/media/icon?v=")));
    mvc.perform(get(g.path() + "/media/icon")).andExpect(content().bytes(image.toByteArray()));
    db.update(
        "update rate_limit set hits=30 where bucket=?",
        "game:verify:id:" + Accounts.hash(g.platformId));
    mvc.perform(machine(g, "/provider/verify")).andExpect(status().isTooManyRequests());
  }
}
