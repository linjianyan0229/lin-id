package com.linyan.id;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.linyan.id.account.Accounts;
import com.linyan.id.applications.Clients;
import com.linyan.id.common.ApiException;
import com.linyan.id.notification.MailService;
import java.util.*;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:postgresql://127.0.0.1:5432/linyan_test",
      "id.key-path=../.local/test-signing.jwk"
    })
@AutoConfigureMockMvc
class IdentityIntegrationTest {
  @Autowired Accounts accounts;
  @Autowired JdbcTemplate db;
  @Autowired Clients clients;
  @Autowired MockMvc mvc;
  @MockitoBean MailService mail;

  String email() {
    return "test-" + UUID.randomUUID() + "@example.test";
  }

  String register(String email) {
    return (String)
        accounts.register(email, "integration-password-long", "Integration", "en-US").get("id");
  }

  String token(String purpose) {
    var c = ArgumentCaptor.forClass(String.class);
    verify(mail, atLeastOnce()).send(anyString(), eq(purpose), c.capture(), anyString());
    return c.getValue();
  }

  @Test
  void normalizationAndStableIdentity() {
    String email = email();
    String id = register(" " + email.toUpperCase(Locale.ROOT) + " ");
    var user = accounts.get(id);
    assertThat(user.get("email")).isEqualTo(email);
    assertThat(user.get("verified")).isEqualTo(false);
    assertThat(user.get("role")).isEqualTo("USER");
    accounts.profile(id, "New name", "zh-CN");
    assertThat(accounts.get(id).get("id")).isEqualTo(id);
    assertThatThrownBy(() -> register(email))
        .isInstanceOfSatisfying(
            ApiException.class, e -> assertThat(e.code).isEqualTo("EMAIL_IN_USE"));
  }

  @Test
  void verificationIsHashedAndSingleUse() {
    String id = register(email());
    String t = token("VERIFY");
    assertThat(
            db.queryForObject(
                "select token_hash from verification_token where user_id=?", String.class, id))
        .isEqualTo(Accounts.hash(t))
        .isNotEqualTo(t);
    accounts.verify(t);
    assertThat(accounts.get(id).get("verified")).isEqualTo(true);
    assertThatThrownBy(() -> accounts.verify(t))
        .isInstanceOfSatisfying(
            ApiException.class, e -> assertThat(e.code).isEqualTo("TOKEN_INVALID"));
  }

  @Test
  void expiredCredentialCannotBeConsumed() {
    String id = register(email());
    String t = token("VERIFY");
    db.update(
        "update verification_token set expires_at=now()-interval '1 second' where user_id=?", id);
    assertThatThrownBy(() -> accounts.verify(t))
        .isInstanceOfSatisfying(
            ApiException.class, e -> assertThat(e.code).isEqualTo("TOKEN_INVALID"));
    assertThat(accounts.get(id).get("verified")).isEqualTo(false);
  }

  @Test
  void resetInvalidatesCredentialsAndSessions() {
    String email = email(), id = register(email);
    accounts.requestMail(email, "RESET");
    String t = token("RESET");
    db.update(
        "insert into"
            + " spring_session(primary_id,session_id,creation_time,last_access_time,max_inactive_interval,expiry_time,principal_name)"
            + " values(?,?,0,0,1800,?,?)",
        UUID.randomUUID().toString(),
        UUID.randomUUID().toString(),
        System.currentTimeMillis() + 1800000,
        id);
    accounts.reset(t, "changed-password-long");
    assertThat(
            db.queryForObject(
                "select count(*) from spring_session where principal_name=?", Integer.class, id))
        .isZero();
    assertThatThrownBy(() -> accounts.reset(t, "another-password-long"))
        .isInstanceOf(ApiException.class);
    assertThat(accounts.loadUserByUsername(email).getPassword()).startsWith("{bcrypt}");
  }

  @Test
  void mailFailureRollsBackRegistration() {
    String email = email();
    doThrow(new ApiException(503, "MAIL_UNAVAILABLE"))
        .when(mail)
        .send(eq(email), eq("VERIFY"), anyString(), anyString());
    assertThatThrownBy(() -> register(email)).isInstanceOf(ApiException.class);
    assertThat(
            db.queryForObject(
                "select count(*) from identity_email where normalized=?", Integer.class, email))
        .isZero();
  }

  @Test
  void serviceEnforcesCallbackAndScopeBoundary() {
    String id = "integration-" + UUID.randomUUID();
    assertThatThrownBy(
            () ->
                clients.upsert(
                    "test",
                    id,
                    "Unsafe",
                    "PUBLIC",
                    List.of("https://example.com/*"),
                    Set.of("openid"),
                    true))
        .isInstanceOf(ApiException.class);
    assertThatThrownBy(
            () ->
                clients.upsert(
                    "test",
                    id,
                    "Unsafe",
                    "PUBLIC",
                    List.of("https://example.com/callback"),
                    Set.of("openid", "admin"),
                    true))
        .isInstanceOf(ApiException.class);
    var c =
        clients.upsert(
            "test",
            id,
            "Public",
            "PUBLIC",
            List.of("http://127.0.0.1:3001/callback"),
            Set.of("openid"),
            true);
    assertThat(c).doesNotContainKey("secret");
    assertThat(clients.raw(id).getClientSettings().isRequireProofKey()).isTrue();
    clients.status("test", id, false);
    assertThat(clients.findByClientId(id)).isNull();
  }

  @Test
  void adminAndCsrfAreEnforcedByFilters() throws Exception {
    mvc.perform(get("/api/v1/admin/users")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/v1/admin/users").with(user("ordinary").roles("USER")))
        .andExpect(status().isUnauthorized());
    mvc.perform(post("/api/v1/auth/register").contentType("application/json").content("{}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void defaultAvatarUsesTheJadeGradientSvgAndKeepsItsCachePolicy() throws Exception {
    var response =
        mvc.perform(get("/api/v1/avatar/00000000-0000-0000-0000-000000000001"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse();

    assertThat(response.getContentType()).isEqualTo("image/svg+xml");
    assertThat(response.getHeader("Cache-Control")).contains("86400");
    assertThat(response.getContentAsString())
        .contains("linearGradient")
        .contains("#0A1319")
        .contains("#0E2429")
        .contains("#0F9D7A")
        .contains("#2DD4BF")
        .contains(">00</text>");
  }

  @Test
  void passwordLimitsAreBytesAware() {
    assertThatThrownBy(() -> Accounts.password("short")).isInstanceOf(ApiException.class);
    assertThatThrownBy(() -> Accounts.password("密".repeat(25))).isInstanceOf(ApiException.class);
    assertThatCode(() -> Accounts.password("密".repeat(12))).doesNotThrowAnyException();
  }

  @Test
  void realOrdinaryAccountCannotUseAdminEndpoints() throws Exception {
    String id = register(email());
    mvc.perform(get("/api/v1/admin/users").with(user(id).roles("USER")))
        .andExpect(status().isForbidden());
  }

  @Autowired org.springframework.security.oauth2.jwt.JwtEncoder encoder;
  @Autowired org.springframework.security.oauth2.jwt.JwtDecoder decoder;

  @Test
  void expiredSignedAccessTokenIsRejected() {
    var now = java.time.Instant.now();
    var claims =
        org.springframework.security.oauth2.jwt.JwtClaimsSet.builder()
            .issuer("http://127.0.0.1:5173")
            .subject("expiry-test")
            .issuedAt(now.minusSeconds(600))
            .expiresAt(now.minusSeconds(120))
            .build();
    var token =
        encoder
            .encode(org.springframework.security.oauth2.jwt.JwtEncoderParameters.from(claims))
            .getTokenValue();
    assertThatThrownBy(() -> decoder.decode(token))
        .isInstanceOf(org.springframework.security.oauth2.jwt.JwtValidationException.class);
  }
}
