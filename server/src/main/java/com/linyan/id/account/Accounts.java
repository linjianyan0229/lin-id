package com.linyan.id.account;

import com.linyan.id.audit.AuditService;
import com.linyan.id.common.ApiException;
import com.linyan.id.notification.MailService;
import com.linyan.id.sessions.SessionService;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Accounts implements UserDetailsService {
  private final JdbcTemplate db;
  private final PasswordEncoder passwords;
  private final MailService mail;
  private final AuditService audit;
  private final SessionService sessions;
  private final com.linyan.id.settings.SystemSettingsService settings;

  public Accounts(
      JdbcTemplate db,
      PasswordEncoder passwords,
      MailService mail,
      AuditService audit,
      SessionService sessions,
      com.linyan.id.settings.SystemSettingsService settings) {
    this.db = db;
    this.passwords = passwords;
    this.mail = mail;
    this.audit = audit;
    this.sessions = sessions;
    this.settings = settings;
  }

  public boolean registrationOpen() {
    return settings.registration().registrationOpen();
  }

  public static String normalize(String email) {
    if (email == null) throw new ApiException(400, "VALIDATION_ERROR");
    String v = email.strip().toLowerCase(Locale.ROOT);
    if (v.length() > 254 || !v.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"))
      throw new ApiException(400, "VALIDATION_ERROR");
    return v;
  }

  public static void password(String value) {
    if (value == null || value.length() < 12 || value.getBytes(StandardCharsets.UTF_8).length > 72)
      throw new ApiException(400, "VALIDATION_ERROR");
  }

  public static String nickname(String value) {
    if (value == null || value.strip().isEmpty() || value.strip().length() > 80)
      throw new ApiException(400, "VALIDATION_ERROR");
    return value.strip();
  }

  public static String hash(String token) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  public Map<String, Object> get(String id) {
    var rows =
        db.queryForList(
            "select u.id,u.nickname,u.status,u.role,u.locale,u.created_at,e.normalized"
                + " email,e.verified,a.updated_at from id_user u join identity_email e on"
                + " e.user_id=u.id left join user_avatar a on a.user_id=u.id where u.id=?",
            id);
    if (rows.isEmpty()) throw new ApiException(404, "NOT_FOUND");
    var r = rows.get(0);
    var version = (java.sql.Timestamp) r.get("updated_at");
    return Map.of(
        "id",
        r.get("id"),
        "nickname",
        r.get("nickname"),
        "email",
        r.get("email"),
        "verified",
        r.get("verified"),
        "status",
        r.get("status"),
        "role",
        r.get("role"),
        "locale",
        r.get("locale"),
        "createdAt",
        ((java.sql.Timestamp) r.get("created_at")).toInstant().toString(),
        "avatar",
        "/api/v1/avatar/" + id + (version == null ? "" : "?v=" + version.getTime()),
        "hasCustomAvatar",
        version != null);
  }

  public void requireActive(String id, boolean verified) {
    var u = get(id);
    if (!"ACTIVE".equals(u.get("status"))) throw new ApiException(403, "ACCOUNT_DISABLED");
    if (verified && !Boolean.TRUE.equals(u.get("verified")))
      throw new ApiException(403, "EMAIL_UNVERIFIED");
  }

  @Override
  public UserDetails loadUserByUsername(String input) {
    String value = input.strip().toLowerCase(Locale.ROOT);
    var rows =
        db.queryForList(
            "select u.id,u.status,u.role,p.password_hash from id_user u join identity_email e on"
                + " e.user_id=u.id join password_credential p on p.user_id=u.id where"
                + " e.normalized=? or u.id=?",
            value,
            value);
    if (rows.isEmpty()) throw new UsernameNotFoundException("INVALID_CREDENTIALS");
    var u = rows.get(0);
    return User.withUsername((String) u.get("id"))
        .password((String) u.get("password_hash"))
        .roles((String) u.get("role"))
        .disabled(!"ACTIVE".equals(u.get("status")))
        .build();
  }

  @Transactional
  public Map<String, Object> register(String email, String password, String name, String locale) {
    if (!registrationOpen()) throw new ApiException(403, "REGISTRATION_CLOSED");
    password(password);
    String normalized = normalize(email);
    name = nickname(name);
    if (Boolean.TRUE.equals(
        db.queryForObject(
            "select exists(select 1 from identity_email where normalized=?)",
            Boolean.class,
            normalized))) throw new ApiException(409, "EMAIL_IN_USE");
    String id = UUID.randomUUID().toString();
    db.update(
        "insert into id_user(id,nickname,locale) values(?,?,?)",
        id,
        name,
        "en-US".equals(locale) ? "en-US" : "zh-CN");
    db.update("insert into identity_email(user_id,normalized) values(?,?)", id, normalized);
    db.update(
        "insert into password_credential(user_id,password_hash) values(?,?)",
        id,
        passwords.encode(password));
    issue(id, "VERIFY");
    audit.record(id, id, "REGISTER", "SUCCESS");
    return get(id);
  }

  public void issue(String id, String purpose) {
    var u = get(id);
    if (!"ACTIVE".equals(u.get("status"))) return;
    byte[] random = new byte[32];
    new SecureRandom().nextBytes(random);
    String token = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    db.update("delete from verification_token where user_id=? and purpose=?", id, purpose);
    db.update(
        "insert into verification_token(token_hash,user_id,purpose,expires_at) values(?,?,?,?)",
        hash(token),
        id,
        purpose,
        java.sql.Timestamp.from(
            Instant.now().plusSeconds("VERIFY".equals(purpose) ? 86400 : 1800)));
    try {
      mail.send((String) u.get("email"), purpose, token, (String) u.get("locale"));
      audit.record(id, id, "MAIL_SENT", "SUCCESS");
    } catch (ApiException e) {
      audit.mailFailed(id);
      throw e;
    }
  }

  @Transactional
  public void requestMail(String email, String purpose) {
    String normalized = normalize(email);
    var ids =
        db.queryForList(
            "select e.user_id from identity_email e join id_user u on u.id=e.user_id where"
                + " e.normalized=? and u.status='ACTIVE'",
            String.class,
            normalized);
    if (!ids.isEmpty()) {
      if ("VERIFY".equals(purpose) && Boolean.TRUE.equals(get(ids.get(0)).get("verified"))) return;
      try {
        issue(ids.get(0), purpose);
      } catch (ApiException e) {
        // Failure was recorded by issue(); keep the public response uniform.
      }
    }
  }

  private String consume(String token, String purpose) {
    if (token == null || !token.matches("[A-Za-z0-9_-]{43}"))
      throw new ApiException(400, "TOKEN_INVALID");
    var ids =
        db.queryForList(
            "delete from verification_token where token_hash=? and purpose=? and expires_at>now()"
                + " returning user_id",
            String.class,
            hash(token),
            purpose);
    if (ids.isEmpty()) throw new ApiException(400, "TOKEN_INVALID");
    return ids.get(0);
  }

  @Transactional
  public void verify(String token) {
    String id = consume(token, "VERIFY");
    requireActive(id, false);
    db.update("update identity_email set verified=true where user_id=?", id);
    audit.record(id, id, "EMAIL_VERIFIED", "SUCCESS");
  }

  @Transactional
  public void reset(String token, String password) {
    password(password);
    String id = consume(token, "RESET");
    requireActive(id, false);
    db.update(
        "update password_credential set password_hash=?,changed_at=now() where user_id=?",
        passwords.encode(password),
        id);
    db.update("delete from verification_token where user_id=? and purpose='RESET'", id);
    sessions.invalidate(id, null);
    sessions.revokeTokens(id);
    audit.record(id, id, "PASSWORD_RESET", "SUCCESS");
  }

  @Transactional
  public void changePassword(String id, String old, String value, String keep) {
    password(value);
    var encoded =
        db.queryForObject(
            "select password_hash from password_credential where user_id=?", String.class, id);
    if (old == null || !passwords.matches(old, encoded))
      throw new ApiException(400, "CURRENT_PASSWORD_INVALID");
    db.update(
        "update password_credential set password_hash=?,changed_at=now() where user_id=?",
        passwords.encode(value),
        id);
    db.update("delete from verification_token where user_id=? and purpose='RESET'", id);
    sessions.invalidate(id, keep);
    sessions.revokeTokens(id);
    audit.record(id, id, "PASSWORD_CHANGED", "SUCCESS");
  }

  @Transactional
  public void profile(String id, String name, String locale) {
    db.update(
        "update id_user set nickname=?,locale=? where id=?",
        nickname(name),
        "en-US".equals(locale) ? "en-US" : "zh-CN",
        id);
    audit.record(id, id, "PROFILE_UPDATED", "SUCCESS");
  }
}
