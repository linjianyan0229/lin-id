package com.linyan.id;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.linyan.id.account.Accounts;
import com.linyan.id.notification.MailService;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:postgresql://127.0.0.1:5432/linyan_test",
      "id.key-path=../.local/test-signing.jwk",
      "id.status.probe-interval-ms=3600000"
    })
@AutoConfigureMockMvc
@Transactional
class AvatarStatusAnnouncementTest {
  @Autowired Accounts accounts;
  @Autowired JdbcTemplate db;
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper json;
  @MockitoBean MailService mail;
  String uid;
  static final String AVATAR = "/api/v1/account/avatar", ADMIN = "/api/v1/admin/announcements";

  @BeforeEach
  void setup() {
    uid =
        (String)
            accounts
                .register(
                    UUID.randomUUID() + "@example.test",
                    "integration-password-long",
                    "Profile",
                    "en-US")
                .get("id");
  }

  @Test
  void avatarLifecycle() throws Exception {
    var out = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(48, 32, BufferedImage.TYPE_INT_RGB), "png", out);
    mvc.perform(multipart(AVATAR).file("file", out.toByteArray()).with(user(uid)).with(csrf()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hasCustomAvatar").value(true));
    mvc.perform(get("/api/v1/auth/me").with(user(uid)))
        .andExpect(
            jsonPath("$.avatar")
                .value(org.hamcrest.Matchers.startsWith("/api/v1/avatar/" + uid + "?v=")))
        .andExpect(jsonPath("$.hasCustomAvatar").value(true));
    mvc.perform(get("/api/v1/avatar/" + uid))
        .andExpect(content().contentType("image/png"))
        .andExpect(content().bytes(out.toByteArray()))
        .andExpect(header().string("X-Content-Type-Options", "nosniff"))
        .andExpect(header().string("Content-Security-Policy", "default-src 'none'"));
    mvc.perform(delete(AVATAR).with(user(uid)).with(csrf()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.hasCustomAvatar").value(false));
    mvc.perform(get("/api/v1/avatar/" + uid)).andExpect(content().contentType("image/svg+xml"));
  }

  @Test
  void invalidAvatar() throws Exception {
    mvc.perform(
            multipart(AVATAR)
                .file(new MockMultipartFile("file", "test.png", "image/png", "<svg/>".getBytes()))
                .with(user(uid))
                .with(csrf()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("AVATAR_INVALID"));
    mvc.perform(
            multipart(AVATAR)
                .file("file", new byte[5 * 1024 * 1024 + 1])
                .with(user(uid))
                .with(csrf()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("AVATAR_TOO_LARGE"));
  }

  @Test
  void probesAndPublicHistory() throws Exception {
    String check = "/api/v1/admin/status/check";
    var count = "select count(*) from service_status_sample";
    int before = db.queryForObject(count, Integer.class);
    assertThat(before).isPositive();
    mvc.perform(post(check).with(user(uid)).with(csrf())).andExpect(status().isForbidden());
    mvc.perform(post(check).with(user(uid).roles("ADMIN")).with(csrf())).andExpect(status().isOk());
    assertThat(db.queryForObject(count, Integer.class)).isEqualTo(before + 1);
    var body =
        mvc.perform(get("/api/v1/status?range=24h"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.components.length()").value(5))
            .andExpect(jsonPath("$.components[0].bars.length()").value(48))
            .andExpect(jsonPath("$.components[4].status").value("NOT_CONFIGURED"))
            .andExpect(jsonPath("$.uptimePercent").isNumber())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(json.readTree(body).get("uptimePercent").asDouble()).isBetween(0d, 100d);
    assertThat(body)
        .doesNotContain(
            "local-development-only", "password", "smtp", "127.0.0.1", "Exception", "stackTrace");
    mvc.perform(get("/api/v1/status?range=7d"))
        .andExpect(jsonPath("$.components[0].bars.length()").value(28));
    mvc.perform(get("/api/v1/status?range=30d")).andExpect(status().isBadRequest());
  }

  String create(String title, String placement, boolean pinned, String window) throws Exception {
    var result =
        mvc.perform(
                post(ADMIN)
                    .with(user(uid).roles("ADMIN"))
                    .with(csrf())
                    .contentType("application/json")
                    .content(
                        """
                        {"titleZh":"%s","contentZh":"hello","level":"INFO","placement":"%s",
                          "pinned":%s,"confirmed":true%s}
                        """
                            .formatted(title, placement, pinned, window)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.titleEn").value(title))
            .andReturn();
    return json.readTree(result.getResponse().getContentAsString()).get("id").asText();
  }

  @Test
  void announcementWindowsAndPlacement() throws Exception {
    mvc.perform(get(ADMIN).with(user(uid))).andExpect(status().isForbidden());
    db.update("delete from announcement");
    String id = create("Pinned", "STATUS", true, ",\"startsAt\":\"2020-01-01T00:00:00Z\"");
    create("Global", "ALL", false, "");
    create("Later", "ALL", false, ",\"startsAt\":\"2090-01-01T00:00:00Z\"");
    create("Past", "ALL", false, ",\"endsAt\":\"2020-01-01T00:00:00Z\"");
    var url = "/api/v1/announcements?placement=";
    mvc.perform(get(url + "STATUS"))
        .andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[0].id").value(id));
    mvc.perform(get(url + "AUTH")).andExpect(jsonPath("$.length()").value(1));
    mvc.perform(get(ADMIN + "?filter=SCHEDULED").with(user(uid).roles("ADMIN")))
        .andExpect(jsonPath("$.total").value(1))
        .andExpect(jsonPath("$.items[0].titleZh").value("Later"));
    mvc.perform(
            put(ADMIN + "/" + id)
                .with(user(uid).roles("ADMIN"))
                .with(csrf())
                .contentType("application/json")
                .content(
                    """
{"titleEn":"Test","contentEn":"Text","level":"INFO","placement":"ALL","confirmed":true,
 "startsAt":"2026-01-01T00:00:00Z","endsAt":"2025-01-01T00:00:00Z"}
"""))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("ANNOUNCEMENT_WINDOW_INVALID"));
    mvc.perform(
            patch(ADMIN + "/" + id + "/status")
                .with(user(uid).roles("ADMIN"))
                .with(csrf())
                .contentType("application/json")
                .content("{\"active\":false,\"confirmed\":true}"))
        .andExpect(status().isNoContent());
    mvc.perform(get(url + "STATUS")).andExpect(jsonPath("$.length()").value(1));
    mvc.perform(
            delete(ADMIN + "/" + id + "?confirmed=true")
                .with(user(uid).roles("ADMIN"))
                .with(csrf()))
        .andExpect(status().isNoContent());
  }
}
