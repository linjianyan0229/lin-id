package com.linyan.id.settings;

import com.linyan.id.common.ApiException;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SystemSettingsService {
  private final JdbcTemplate db;
  private final SettingCrypto crypto;
  private final Environment env;
  private volatile Map<String, String> cache = Map.of();
  private volatile long expires;

  public SystemSettingsService(JdbcTemplate db, SettingCrypto crypto, Environment env) {
    this.db = db;
    this.crypto = crypto;
    this.env = env;
  }

  private synchronized Map<String, String> values() {
    if (System.nanoTime() >= expires) {
      Map<String, String> next = new HashMap<>();
      db.query(
          "select setting_key,setting_value,encrypted from system_setting",
          rs -> {
            String value = rs.getString(2);
            next.put(rs.getString(1), rs.getBoolean(3) ? crypto.decrypt(value) : value);
          });
      cache = Map.copyOf(next);
      expires = System.nanoTime() + 10_000_000_000L;
    }
    return cache;
  }

  public void invalidate() {
    expires = 0;
  }

  private String get(String key, String fallback) {
    return values().getOrDefault(key, fallback);
  }

  private boolean bool(String key, boolean fallback) {
    return Boolean.parseBoolean(get(key, String.valueOf(fallback)));
  }

  private String property(String key, String fallback) {
    return env.getProperty(key, fallback);
  }

  public record RegistrationSettings(
      boolean registrationOpen, boolean allowUserAppCreation, int maxAppsPerUser) {}

  public record MailSettings(
      boolean enabled,
      String host,
      int port,
      String encryption,
      boolean auth,
      String username,
      String password,
      String from,
      String fromName,
      String verifyFrom,
      String resetFrom) {
    @Override
    public String toString() {
      return "MailSettings[redacted]";
    }
  }

  public record TurnstileSettings(
      boolean enabled,
      String siteKey,
      String secretKey,
      boolean protectRegister,
      boolean protectLogin,
      boolean protectForgotPassword,
      boolean protectResendVerification,
      String theme) {
    public boolean protects(String action) {
      return switch (action) {
        case "register" -> protectRegister;
        case "login" -> protectLogin;
        case "forgot_password" -> protectForgotPassword;
        case "resend_verification" -> protectResendVerification;
        default -> false;
      };
    }

    @Override
    public String toString() {
      return "TurnstileSettings[redacted]";
    }
  }

  public RegistrationSettings registration() {
    return new RegistrationSettings(
        bool("registration.open", Boolean.parseBoolean(property("id.registration-open", "true"))),
        bool("registration.allow_user_app_creation", true),
        Integer.parseInt(get("registration.max_apps_per_user", "20")));
  }

  public MailSettings mail() {
    return new MailSettings(
        bool("mail.enabled", false),
        get("mail.host", property("spring.mail.host", "")),
        Integer.parseInt(get("mail.port", property("spring.mail.port", "1025"))),
        get(
            "mail.encryption",
            Boolean.parseBoolean(property("spring.mail.properties.mail.smtp.ssl.enable", "false"))
                ? "SSL_TLS"
                : Boolean.parseBoolean(
                        property("spring.mail.properties.mail.smtp.starttls.enable", "false"))
                    ? "STARTTLS"
                    : "NONE"),
        bool(
            "mail.auth",
            Boolean.parseBoolean(property("spring.mail.properties.mail.smtp.auth", "false"))),
        get("mail.username", property("spring.mail.username", "")),
        get("mail.password", property("spring.mail.password", "")),
        get("mail.from", property("id.mail-from", "id@localhost")),
        get("mail.from_name", ""),
        get("mail.verify_from", ""),
        get("mail.reset_from", ""));
  }

  public TurnstileSettings turnstile() {
    return new TurnstileSettings(
        bool("turnstile.enabled", false),
        get("turnstile.site_key", ""),
        get("turnstile.secret_key", ""),
        bool("turnstile.protect_register", true),
        bool("turnstile.protect_login", false),
        bool("turnstile.protect_forgot_password", true),
        bool("turnstile.protect_resend_verification", true),
        get("turnstile.theme", "auto"));
  }

  public Map<String, Object> mailView() {
    var c = mail();
    Map<String, Object> v = new LinkedHashMap<>();
    v.put("enabled", c.enabled());
    v.put("source", c.enabled() ? "database" : "environment");
    v.put("host", c.host());
    v.put("port", c.port());
    v.put("encryption", c.encryption());
    v.put("auth", c.auth());
    v.put("username", c.username());
    v.put("hasPassword", !c.password().isEmpty());
    v.put("from", c.from());
    v.put("fromName", c.fromName());
    v.put("verifyFrom", c.verifyFrom());
    v.put("resetFrom", c.resetFrom());
    return v;
  }

  public Map<String, Object> turnstileView() {
    var c = turnstile();
    return Map.of(
        "enabled",
        c.enabled(),
        "siteKey",
        c.siteKey(),
        "hasSecretKey",
        !c.secretKey().isEmpty(),
        "protectRegister",
        c.protectRegister(),
        "protectLogin",
        c.protectLogin(),
        "protectForgotPassword",
        c.protectForgotPassword(),
        "protectResendVerification",
        c.protectResendVerification(),
        "theme",
        c.theme());
  }

  public Object snapshot() {
    return Map.of("registration", registration(), "mail", mailView(), "turnstile", turnstileView());
  }

  public Map<String, Object> publicAuthConfig() {
    var r = registration();
    var c = turnstile();
    return Map.of(
        "registrationOpen",
        r.registrationOpen(),
        "allowUserAppCreation",
        r.allowUserAppCreation(),
        "turnstile",
        Map.of(
            "enabled",
            c.enabled(),
            "siteKey",
            c.enabled() ? c.siteKey() : "",
            "theme",
            c.theme(),
            "actions",
            Map.of(
                "register",
                c.protectRegister(),
                "login",
                c.protectLogin(),
                "forgotPassword",
                c.protectForgotPassword(),
                "resendVerification",
                c.protectResendVerification())));
  }

  private void put(String actor, Map<String, String> values) {
    for (var e : values.entrySet()) {
      boolean secret = Set.of("mail.password", "turnstile.secret_key").contains(e.getKey());
      db.update(
          "insert into system_setting(setting_key,setting_value,encrypted,updated_by)"
              + " values(?,?,?,?) on conflict(setting_key) do update set"
              + " setting_value=excluded.setting_value,encrypted=excluded.encrypted,updated_by=excluded.updated_by,updated_at=now()",
          e.getKey(),
          secret ? crypto.encrypt(e.getValue()) : e.getValue(),
          secret,
          actor);
    }
    // Do not populate the cache before the surrounding transaction commits.
    if (org.springframework.transaction.support.TransactionSynchronizationManager
        .isSynchronizationActive()) {
      org.springframework.transaction.support.TransactionSynchronizationManager
          .registerSynchronization(
              new org.springframework.transaction.support.TransactionSynchronization() {
                @Override
                public void afterCommit() {
                  invalidate();
                }
              });
    } else invalidate();
  }

  @Transactional
  public RegistrationSettings saveRegistration(String actor, RegistrationSettings c) {
    if (c.maxAppsPerUser() < 1 || c.maxAppsPerUser() > 100)
      throw new ApiException(400, "VALIDATION_ERROR");
    put(
        actor,
        Map.of(
            "registration.open",
            String.valueOf(c.registrationOpen()),
            "registration.allow_user_app_creation",
            String.valueOf(c.allowUserAppCreation()),
            "registration.max_apps_per_user",
            String.valueOf(c.maxAppsPerUser())));
    return c;
  }

  public static String text(String value) {
    return value == null ? "" : value.strip();
  }

  private static void email(String value, boolean required) {
    if ((!value.isEmpty() || required)
        && (value.length() > 254 || !value.matches("[^\\s@]+@[^\\s@]+")))
      throw new ApiException(400, "VALIDATION_ERROR");
  }

  public MailSettings mailDraft(MailInput r) {
    var saved = mail();
    String password =
        Boolean.TRUE.equals(r.clearPassword())
            ? ""
            : r.password() == null || r.password().isEmpty() ? saved.password() : r.password();
    var c =
        new MailSettings(
            r.enabled(),
            text(r.host()),
            r.port(),
            text(r.encryption()),
            r.auth(),
            text(r.username()),
            password,
            text(r.from()),
            text(r.fromName()),
            text(r.verifyFrom()),
            text(r.resetFrom()));
    if (c.port() < 1
        || c.port() > 65535
        || !Set.of("NONE", "STARTTLS", "SSL_TLS").contains(c.encryption())
        || c.host().length() > 253
        || c.host().chars().anyMatch(Character::isWhitespace)
        || c.host().contains("/")
        || c.host().contains("\\")
        || c.username().length() > 254
        || c.password().length() > 4096
        || c.fromName().length() > 100
        || c.fromName().contains("\r")
        || c.fromName().contains("\n")
        || (c.enabled()
            && (c.host().isEmpty()
                || (c.auth() && (c.username().isEmpty() || c.password().isEmpty())))))
      throw new ApiException(400, "VALIDATION_ERROR");
    email(c.from(), c.enabled());
    email(c.verifyFrom(), false);
    email(c.resetFrom(), false);
    return c;
  }

  public record MailInput(
      boolean enabled,
      String host,
      int port,
      String encryption,
      boolean auth,
      String username,
      String password,
      Boolean clearPassword,
      String from,
      String fromName,
      String verifyFrom,
      String resetFrom,
      boolean confirmed) {}

  @Transactional
  public void saveMail(String actor, MailInput r) {
    var c = mailDraft(r);
    Map<String, String> v = new HashMap<>();
    v.put("mail.enabled", String.valueOf(c.enabled()));
    v.put("mail.host", c.host());
    v.put("mail.port", String.valueOf(c.port()));
    v.put("mail.encryption", c.encryption());
    v.put("mail.auth", String.valueOf(c.auth()));
    v.put("mail.username", c.username());
    if (!Boolean.TRUE.equals(r.clearPassword()) && !c.password().isEmpty())
      v.put("mail.password", c.password());
    else if (Boolean.TRUE.equals(r.clearPassword())) v.put("mail.password", "");
    v.put("mail.from", c.from());
    v.put("mail.from_name", c.fromName());
    v.put("mail.verify_from", c.verifyFrom());
    v.put("mail.reset_from", c.resetFrom());
    put(actor, v);
  }

  public record TurnstileInput(
      boolean enabled,
      String siteKey,
      String secretKey,
      boolean clearSecretKey,
      boolean protectRegister,
      boolean protectLogin,
      boolean protectForgotPassword,
      boolean protectResendVerification,
      String theme,
      boolean confirmed) {}

  @Transactional
  public void saveTurnstile(String actor, TurnstileInput r) {
    String secret =
        r.clearSecretKey()
            ? ""
            : text(r.secretKey()).isEmpty() ? turnstile().secretKey() : text(r.secretKey());
    String site = text(r.siteKey());
    if (r.enabled() && (site.isEmpty() || secret.isEmpty()))
      throw new ApiException(400, "TURNSTILE_CONFIG_INVALID");
    if (site.length() > 256
        || secret.length() > 4096
        || r.theme() == null
        || !Set.of("auto", "light", "dark").contains(r.theme()))
      throw new ApiException(400, "VALIDATION_ERROR");
    put(
        actor,
        Map.of(
            "turnstile.enabled",
            String.valueOf(r.enabled()),
            "turnstile.site_key",
            site,
            "turnstile.secret_key",
            secret,
            "turnstile.protect_register",
            String.valueOf(r.protectRegister()),
            "turnstile.protect_login",
            String.valueOf(r.protectLogin()),
            "turnstile.protect_forgot_password",
            String.valueOf(r.protectForgotPassword()),
            "turnstile.protect_resend_verification",
            String.valueOf(r.protectResendVerification()),
            "turnstile.theme",
            r.theme()));
  }
}
