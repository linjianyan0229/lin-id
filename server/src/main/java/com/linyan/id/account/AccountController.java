package com.linyan.id.account;

import com.linyan.id.authentication.RateLimits;
import com.linyan.id.common.ApiException;
import com.linyan.id.sessions.SessionService;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1")
public class AccountController {
  private final Accounts accounts;
  private final AvatarService avatars;
  private final RateLimits limits;
  private final SessionService sessions;
  private final JdbcTemplate db;
  private final com.linyan.id.audit.AuditService audit;
  private final com.linyan.id.settings.SystemSettingsService settings;
  private final com.linyan.id.authentication.TurnstileService turnstile;

  public AccountController(
      Accounts a,
      AvatarService avatars,
      RateLimits l,
      SessionService s,
      JdbcTemplate db,
      com.linyan.id.audit.AuditService audit,
      com.linyan.id.settings.SystemSettingsService settings,
      com.linyan.id.authentication.TurnstileService turnstile) {
    accounts = a;
    this.avatars = avatars;
    limits = l;
    sessions = s;
    this.db = db;
    this.audit = audit;
    this.settings = settings;
    this.turnstile = turnstile;
  }

  public record Registration(
      @NotBlank String email,
      @NotBlank String password,
      @NotBlank String nickname,
      String locale,
      String turnstileToken) {}

  public record Mail(@NotBlank String email, String turnstileToken) {}

  public record Token(@NotBlank String token) {}

  public record Reset(@NotBlank String token, @NotBlank String password) {}

  public record Password(@NotBlank String currentPassword, @NotBlank String password) {}

  public record Profile(@NotBlank String nickname, String locale) {}

  @GetMapping("/auth/csrf")
  public Map<String, String> csrf(CsrfToken token) {
    return Map.of("token", token.getToken(), "headerName", token.getHeaderName());
  }

  @GetMapping("/auth/config")
  public Object config() {
    return settings.publicAuthConfig();
  }

  @GetMapping("/auth/me")
  public Object me(Principal p) {
    if (p == null) throw new ApiException(401, "AUTH_REQUIRED");
    return accounts.get(p.getName());
  }

  @PostMapping("/auth/register")
  @ResponseStatus(HttpStatus.CREATED)
  public Object register(@Valid @RequestBody Registration r, HttpServletRequest req) {
    limits.hit("register:" + req.getRemoteAddr(), 10, 3600);
    turnstile.verify("register", r.turnstileToken, req.getRemoteAddr());
    return accounts.register(r.email, r.password, r.nickname, r.locale);
  }

  @PostMapping("/auth/verify")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void verify(@Valid @RequestBody Token r, HttpServletRequest req) {
    limits.hit("verify:" + req.getRemoteAddr(), 30, 900);
    accounts.verify(r.token);
  }

  @PostMapping("/auth/forgot-password")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Map<String, String> forgot(@Valid @RequestBody Mail r, HttpServletRequest req) {
    requestMail(r.email, "RESET", r.turnstileToken, req);
    return Map.of("status", "accepted");
  }

  @PostMapping("/auth/resend-verification")
  @ResponseStatus(HttpStatus.ACCEPTED)
  public Map<String, String> resend(@Valid @RequestBody Mail r, HttpServletRequest req) {
    requestMail(r.email, "VERIFY", r.turnstileToken, req);
    return Map.of("status", "accepted");
  }

  private void requestMail(String email, String purpose, String token, HttpServletRequest req) {
    limits.hit("mail-ip:" + req.getRemoteAddr(), 30, 3600);
    limits.hit("mail-address:" + Accounts.normalize(email), 3, 300);
    turnstile.verify(
        "RESET".equals(purpose) ? "forgot_password" : "resend_verification",
        token,
        req.getRemoteAddr());
    accounts.requestMail(email, purpose);
  }

  @PostMapping("/auth/reset-password")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void reset(@Valid @RequestBody Reset r, HttpServletRequest req) {
    limits.hit("reset:" + req.getRemoteAddr(), 20, 900);
    accounts.reset(r.token, r.password);
  }

  @PatchMapping("/account/profile")
  public Object profile(Principal p, @Valid @RequestBody Profile r) {
    accounts.profile(p.getName(), r.nickname, r.locale);
    return accounts.get(p.getName());
  }

  @PostMapping("/account/password")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void password(Principal p, @Valid @RequestBody Password r, HttpServletRequest req) {
    limits.hit("password:" + p.getName(), 10, 900);
    accounts.changePassword(p.getName(), r.currentPassword, r.password, req.getSession().getId());
  }

  @GetMapping("/account/sessions")
  public Object sessions(Principal p, HttpServletRequest req) {
    return sessions.list(p.getName(), req.getSession().getId());
  }

  @DeleteMapping("/account/sessions/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void removeSession(Principal p, @PathVariable String id) {
    sessions.remove(p.getName(), id);
    audit.record(p.getName(), p.getName(), "SESSIONS_REVOKED", "SUCCESS");
  }

  @DeleteMapping("/account/sessions")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void removeOtherSessions(Principal p, HttpServletRequest req) {
    sessions.invalidate(p.getName(), req.getSession().getId());
    audit.record(p.getName(), p.getName(), "SESSIONS_REVOKED", "SUCCESS");
  }

  @GetMapping("/account/audit")
  public Object audit(Principal p) {
    return db.queryForList(
        "select action,result,created_at from audit_event where actor=? order by created_at desc"
            + " limit 50",
        p.getName());
  }

  @PostMapping("/account/avatar")
  public Object uploadAvatar(Principal p, @RequestParam(required = false) MultipartFile file) {
    accounts.requireActive(p.getName(), false);
    limits.hit("avatar:" + p.getName(), 20, 3600);
    avatars.upload(p.getName(), file);
    return accounts.get(p.getName());
  }

  @DeleteMapping("/account/avatar")
  public Object resetAvatar(Principal p) {
    accounts.requireActive(p.getName(), false);
    avatars.reset(p.getName());
    return accounts.get(p.getName());
  }

  @GetMapping("/avatar/{id}")
  public ResponseEntity<byte[]> avatar(@PathVariable String id) {
    String letter = id.substring(0, Math.min(2, id.length())).toUpperCase(Locale.ROOT);
    if (id.matches("pg_[A-Za-z0-9_-]{43}")) {
      letter = id.substring(3, 5).toUpperCase(Locale.ROOT);
      id =
          db
              .queryForList(
                  "select user_id from player_game_account where player_open_id=?",
                  String.class,
                  id)
              .stream()
              .findFirst()
              .orElseThrow(() -> new ApiException(404, "NOT_FOUND"));
    } else if (!id.matches("[a-f0-9-]{36}")) throw new ApiException(404, "NOT_FOUND");
    var response =
        ResponseEntity.ok()
            .header("X-Content-Type-Options", "nosniff")
            .header("Content-Security-Policy", "default-src 'none'")
            .cacheControl(CacheControl.maxAge(java.time.Duration.ofDays(1)).cachePublic());
    var custom = avatars.load(id);
    if (custom.isPresent()) {
      var data = custom.get();
      return response.contentType(MediaType.parseMediaType(data.contentType())).body(data.bytes());
    }

    String svg =
        "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 96 96' width='96' height='96'>"
            + "<defs><linearGradient id='g' x1='0%' y1='0%' x2='100%' y2='100%'>"
            + "<stop offset='0%' stop-color='#0A1319'/><stop offset='52%' stop-color='#0E2429'/>"
            + "<stop offset='100%' stop-color='#0F9D7A'/></linearGradient></defs>"
            + "<rect width='96' height='96' rx='24' fill='url(#g)'/>"
            + "<rect x='2' y='2' width='92' height='92' rx='22' fill='none'"
            + " stroke='#2DD4BF' stroke-opacity='0.28' stroke-width='1.5'/>"
            + "<text x='48' y='58' text-anchor='middle'"
            + " font-family='Inter, -apple-system, BlinkMacSystemFont, sans-serif'"
            + " font-weight='600' font-size='30' letter-spacing='1.5' fill='#F3F6FA'>"
            + letter
            + "</text></svg>";
    return response
        .contentType(MediaType.parseMediaType("image/svg+xml"))
        .body(svg.getBytes(StandardCharsets.UTF_8));
  }
}
