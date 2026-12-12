package com.linyan.id;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.linyan.id.account.Accounts;
import com.linyan.id.applications.Clients;
import com.linyan.id.notification.MailService;
import com.linyan.id.settings.*;
import com.sun.net.httpserver.HttpServer;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:postgresql://127.0.0.1:5432/linyan_test",
      "id.key-path=../.local/test-signing.jwk"
    })
@AutoConfigureMockMvc
class DeveloperAppsAndSettingsTest {
  @Autowired Accounts accounts;
  @Autowired Clients clients;
  @Autowired SystemSettingsService settings;
  @Autowired SettingCrypto crypto;
  @Autowired JdbcTemplate db;
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @MockitoBean MailService mail;
  static volatile int verifyStatus = 200;
  static volatile String verifyBody = "{\"success\":true}";
  static HttpServer verifier;
  String owner, other, administrator;

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) throws Exception {
    verifier = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    verifier.createContext(
        "/siteverify",
        exchange -> {
          exchange.getRequestBody().readAllBytes();
          byte[] bytes = verifyBody.getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(verifyStatus, bytes.length);
          exchange.getResponseBody().write(bytes);
          exchange.close();
        });
    verifier.start();
    registry.add(
        "id.turnstile.verify-url",
        () -> "http://127.0.0.1:" + verifier.getAddress().getPort() + "/siteverify");
  }

  @AfterAll
  static void stop() {
    verifier.stop(0);
  }

  @BeforeEach
  void setup() {
    db.update("delete from system_setting");
    settings.invalidate();
    db.update("delete from rate_limit");
    owner = register(true);
    other = register(true);
    administrator = register(true);
    db.update("update id_user set role='ADMIN' where id=?", administrator);
    verifyStatus = 200;
    verifyBody = "{\"success\":true}";
  }

  @AfterEach
  void cleanup() {
    db.update("delete from system_setting");
    settings.invalidate();
  }

  String register(boolean verified) {
    String id =
        (String)
            accounts
                .register(
                    "p1-" + UUID.randomUUID() + "@example.test",
                    "integration-password-long",
                    "P1 account",
                    "en-US")
                .get("id");
    if (verified) db.update("update identity_email set verified=true where user_id=?", id);
    return id;
  }

  JsonNode create(String user, String body, int expected) throws Exception {
    var response =
        mvc.perform(
                post("/api/v1/account/apps")
                    .with(user(user))
                    .with(csrf())
                    .contentType("application/json")
                    .content(body))
            .andExpect(status().is(expected))
            .andReturn()
            .getResponse();
    return json.readTree(response.getContentAsString());
  }

  String app() throws Exception {
    return create(
            owner, "{\"name\":\"Workspace\",\"homepageUrl\":\"https://app.example.test\"}", 201)
        .path("id")
        .asText();
  }

  void enableCaptcha() {
    settings.saveTurnstile(
        administrator,
        new SystemSettingsService.TurnstileInput(
            true, "public-site", "private-secret", false, true, true, true, true, "auto", true));
  }

  @Test
  void verifiedCreationGeneratesHashedSecretAndBothExactCallbacks() throws Exception {
    String unverified = register(false);
    assertThat(
            create(
                    unverified,
                    "{\"name\":\"App\",\"homepageUrl\":\"https://app.example.test\"}",
                    403)
                .path("code")
                .asText())
        .isEqualTo("EMAIL_UNVERIFIED");
    JsonNode app =
        create(
            owner, "{\"name\":\"Workspace\",\"homepageUrl\":\"https://app.example.test/\"}", 201);
    assertThat(app.path("id").asText()).matches("ly_app_[a-z0-9_-]{16}");
    assertThat(app.path("secret").asText()).hasSize(43);
    var stored = clients.raw(app.path("id").asText());
    assertThat(stored.getClientSecret())
        .startsWith("{bcrypt}")
        .doesNotContain(app.path("secret").asText());
    assertThat(stored.getRedirectUris())
        .containsExactlyInAnyOrder(
            "https://app.example.test/api/auth/linyan/callback",
            "https://app.example.test/auth/callback");
    assertThat(stored.getClientSettings().isRequireProofKey()).isTrue();
    mvc.perform(get("/api/v1/account/apps").with(user(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.count").value(1))
        .andExpect(jsonPath("$.items[0].secret").doesNotExist());
  }

  @Test
  void ownershipEnforcedForEveryMutation() throws Exception {
    String id = app(), base = "/api/v1/account/apps/" + id;
    mvc.perform(get(base).with(user(other))).andExpect(status().isNotFound());
    mvc.perform(
            put(base).with(user(other)).with(csrf()).contentType("application/json").content("{}"))
        .andExpect(status().isNotFound());
    mvc.perform(
            post(base + "/secret")
                .with(user(other))
                .with(csrf())
                .contentType("application/json")
                .content("{\"confirmed\":true}"))
        .andExpect(status().isNotFound());
    mvc.perform(
            patch(base + "/status")
                .with(user(other))
                .with(csrf())
                .contentType("application/json")
                .content("{\"enabled\":false,\"confirmed\":true}"))
        .andExpect(status().isNotFound());
    mvc.perform(delete(base + "?confirmed=true").with(user(other)).with(csrf()))
        .andExpect(status().isNotFound());
    mvc.perform(delete(base + "/icon").with(user(other)).with(csrf()))
        .andExpect(status().isNotFound());
    assertThat(clients.getOwned(owner, id)).containsEntry("enabled", true);
  }

  @Test
  void originQuotaAndAdministratorLockAreEnforced() throws Exception {
    create(
        owner,
        "{\"name\":\"App\",\"homepageUrl\":\"https://app.example.test\",\"backendCallbackUrl\":\"https://other.example.test/callback\"}",
        400);
    settings.saveRegistration(
        administrator, new SystemSettingsService.RegistrationSettings(true, true, 1));
    String id = app();
    assertThat(
            create(owner, "{\"name\":\"Other\",\"homepageUrl\":\"https://app.example.test\"}", 400)
                .path("code")
                .asText())
        .isEqualTo("APP_QUOTA_EXCEEDED");
    clients.status(administrator, id, false);
    mvc.perform(
            patch("/api/v1/account/apps/" + id + "/status")
                .with(user(owner))
                .with(csrf())
                .contentType("application/json")
                .content("{\"enabled\":true,\"confirmed\":true}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("APP_ADMIN_DISABLED"));
    clients.statusForUser(owner, id, false);
    assertThat(clients.getOwned(owner, id)).containsEntry("disabledByAdmin", true);
    clients.status(administrator, id, true);
    clients.statusForUser(owner, id, false);
    clients.statusForUser(owner, id, true);
    assertThat(clients.getOwned(owner, id))
        .containsEntry("enabled", true)
        .containsEntry("disabledByAdmin", false);
    assertThatCode(
            () ->
                Clients.validateSameOriginCallback(
                    "http://127.0.0.1:3001", "http://127.0.0.1:3002/callback"))
        .doesNotThrowAnyException();
  }

  byte[] png() throws Exception {
    var out = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), "png", out);
    return out.toByteArray();
  }

  @Test
  void iconSniffingDimensionsAndSecurityHeaders() throws Exception {
    String id = app(), path = "/api/v1/account/apps/" + id + "/icon";
    mvc.perform(
            multipart(path)
                .file(new MockMultipartFile("file", "icon.png", "text/plain", png()))
                .with(user(owner))
                .with(csrf()))
        .andExpect(status().isOk());
    mvc.perform(get("/api/v1/apps/" + id + "/icon"))
        .andExpect(status().isOk())
        .andExpect(content().contentType("image/png"))
        .andExpect(header().string("X-Content-Type-Options", "nosniff"))
        .andExpect(header().string("Content-Security-Policy", "default-src 'none'"));
    mvc.perform(
            multipart(path)
                .file(new MockMultipartFile("file", "icon.png", "image/png", "<svg/>".getBytes()))
                .with(user(owner))
                .with(csrf()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("ICON_INVALID"));
    mvc.perform(
            multipart(path)
                .file(new MockMultipartFile("file", "huge.png", "image/png", new byte[262145]))
                .with(user(owner))
                .with(csrf()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("ICON_TOO_LARGE"));
    mvc.perform(
            multipart(path)
                .file(new MockMultipartFile("file", "icon.png", "image/png", png()))
                .with(user(other))
                .with(csrf()))
        .andExpect(status().isNotFound());
    byte[] webp =
        Base64.getDecoder().decode("UklGRh4AAABXRUJQVlA4TBEAAAAvD8ADAAfQzj5Ur/+BiOh/AAA=");
    mvc.perform(
            multipart(path)
                .file(new MockMultipartFile("file", "icon.webp", "image/webp", webp))
                .with(user(owner))
                .with(csrf()))
        .andExpect(status().isOk());
    byte[] truncated = Arrays.copyOf(webp, webp.length - 1);
    mvc.perform(
            multipart(path)
                .file(new MockMultipartFile("file", "invalid.webp", "image/webp", truncated))
                .with(user(owner))
                .with(csrf()))
        .andExpect(status().isBadRequest());
    var oversized = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(1025, 16, BufferedImage.TYPE_INT_ARGB), "png", oversized);
    mvc.perform(
            multipart(path)
                .file(
                    new MockMultipartFile("file", "wide.png", "image/png", oversized.toByteArray()))
                .with(user(owner))
                .with(csrf()))
        .andExpect(status().isBadRequest());
  }

  @Test
  void ordinaryUsersCannotReadOrWriteSettingsAndWritesRequireConfirmation() throws Exception {
    mvc.perform(get("/api/v1/admin/settings").with(user(owner))).andExpect(status().isForbidden());
    for (String path : List.of("registration", "mail", "turnstile")) {
      mvc.perform(
              put("/api/v1/admin/settings/" + path)
                  .with(user(owner))
                  .with(csrf())
                  .contentType("application/json")
                  .content("{}"))
          .andExpect(status().isForbidden());
    }
    mvc.perform(
            post("/api/v1/admin/settings/mail/test")
                .with(user(owner))
                .with(csrf())
                .contentType("application/json")
                .content("{}"))
        .andExpect(status().isForbidden());
    mvc.perform(
            put("/api/v1/admin/settings/registration")
                .with(user(administrator).roles("ADMIN"))
                .with(csrf())
                .contentType("application/json")
                .content("{}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void registrationPolicyChangesTakeEffectImmediately() throws Exception {
    settings.saveRegistration(
        administrator, new SystemSettingsService.RegistrationSettings(false, false, 20));
    mvc.perform(get("/api/v1/auth/config")).andExpect(jsonPath("$.registrationOpen").value(false));
    mvc.perform(
            post("/api/v1/auth/register")
                .with(csrf())
                .contentType("application/json")
                .content(
                    "{\"email\":\"closed@example.test\",\"password\":\"registration-password\",\"nickname\":\"Closed\"}"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("REGISTRATION_CLOSED"));
    create(owner, "{\"name\":\"App\",\"homepageUrl\":\"https://app.example.test\"}", 403);
    settings.saveRegistration(
        administrator, new SystemSettingsService.RegistrationSettings(true, true, 20));
    assertThatCode(
            () ->
                accounts.register(
                    "open-" + UUID.randomUUID() + "@example.test",
                    "registration-password",
                    "Open",
                    "en-US"))
        .doesNotThrowAnyException();
  }

  @Test
  void secretsEncryptedRedactedRetainedAndClearable() throws Exception {
    settings.saveMail(
        administrator,
        new SystemSettingsService.MailInput(
            false,
            "localhost",
            1025,
            "NONE",
            false,
            "",
            "smtp-password",
            false,
            "id@localhost",
            "",
            "",
            "",
            true));
    enableCaptcha();
    var stored =
        db.queryForList(
            "select setting_value from system_setting where encrypted=true", String.class);
    assertThat(stored).hasSize(2).allMatch(v -> v.startsWith("enc:v1:"));
    String response =
        mvc.perform(get("/api/v1/admin/settings").with(user(administrator).roles("ADMIN")))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(response)
        .doesNotContain("smtp-password", "private-secret", "enc:v1:")
        .contains("hasPassword", "hasSecretKey");
    settings.saveMail(
        administrator,
        new SystemSettingsService.MailInput(
            false,
            "localhost",
            1025,
            "NONE",
            false,
            "",
            "",
            false,
            "id@localhost",
            "",
            "",
            "",
            true));
    assertThat(settings.mail().password()).isEqualTo("smtp-password");
    settings.saveMail(
        administrator,
        new SystemSettingsService.MailInput(
            false,
            "localhost",
            1025,
            "NONE",
            false,
            "",
            "",
            true,
            "id@localhost",
            "",
            "",
            "",
            true));
    assertThat(settings.mail().password()).isEmpty();
    String ciphertext = crypto.encrypt("round-trip");
    assertThat(crypto.decrypt(ciphertext)).isEqualTo("round-trip");
    assertThat(crypto.encrypt("round-trip")).isNotEqualTo(ciphertext);
    assertThatThrownBy(
            () -> crypto.decrypt(ciphertext.substring(0, ciphertext.length() - 3) + "AAA"))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void turnstileFailsClosedAndProtectsLoginAndMailEndpoints() throws Exception {
    enableCaptcha();
    String body =
        "{\"email\":\"captcha-"
            + UUID.randomUUID()
            + "@example.test\",\"password\":\"registration-password\",\"nickname\":\"Captcha\"";
    mvc.perform(
            post("/api/v1/auth/register")
                .with(csrf())
                .contentType("application/json")
                .content(body + "}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CAPTCHA_REQUIRED"));
    mvc.perform(
            post("/api/v1/auth/login")
                .with(csrf())
                .param("email", (String) accounts.get(owner).get("email"))
                .param("password", "integration-password-long"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CAPTCHA_REQUIRED"));
    verifyBody = "{\"success\":false}";
    mvc.perform(
            post("/api/v1/auth/register")
                .with(csrf())
                .contentType("application/json")
                .content(body + ",\"turnstileToken\":\"invalid\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CAPTCHA_FAILED"));
    verifyBody = "{\"success\":true,\"action\":\"different\"}";
    mvc.perform(post("/api/v1/auth/login").with(csrf()).param("turnstileToken", "wrong-action"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("CAPTCHA_FAILED"));
    verifyStatus = 503;
    mvc.perform(
            post("/api/v1/auth/register")
                .with(csrf())
                .contentType("application/json")
                .content(body + ",\"turnstileToken\":\"service-down\"}"))
        .andExpect(status().isServiceUnavailable())
        .andExpect(jsonPath("$.code").value("CAPTCHA_UNAVAILABLE"));
    verifyStatus = 200;
    verifyBody = "{\"success\":true}";
    mvc.perform(
            post("/api/v1/auth/register")
                .with(csrf())
                .contentType("application/json")
                .content(body + ",\"turnstileToken\":\"ok\"}"))
        .andExpect(status().isCreated());
    mvc.perform(
            post("/api/v1/auth/login")
                .with(csrf())
                .param("email", (String) accounts.get(owner).get("email"))
                .param("password", "integration-password-long")
                .param("turnstileToken", "ok"))
        .andExpect(status().isOk());
    mvc.perform(
            post("/api/v1/auth/forgot-password")
                .with(csrf())
                .contentType("application/json")
                .content("{\"email\":\"unknown@example.test\",\"turnstileToken\":\"ok\"}"))
        .andExpect(status().isAccepted());
    mvc.perform(
            post("/api/v1/auth/resend-verification")
                .with(csrf())
                .contentType("application/json")
                .content("{\"email\":\"missing@example.test\"}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void deletingAppsRemovesCredentialsAndMetadata() throws Exception {
    String id = app();
    clients.deleteForUser(owner, id);
    assertThat(
            db.queryForObject(
                "select count(*) from client_metadata where client_id=?", Integer.class, id))
        .isZero();
    assertThat(clients.findByClientId(id)).isNull();
  }
}
