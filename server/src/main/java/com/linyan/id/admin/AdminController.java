package com.linyan.id.admin;

import com.linyan.id.account.Accounts;
import com.linyan.id.applications.Clients;
import com.linyan.id.audit.AuditService;
import com.linyan.id.common.ApiException;
import com.linyan.id.sessions.SessionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {
  private final JdbcTemplate db;
  private final Accounts accounts;
  private final Clients clients;
  private final AuditService audit;
  private final SessionService sessions;

  public AdminController(
      JdbcTemplate db, Accounts a, Clients c, AuditService audit, SessionService s) {
    this.db = db;
    accounts = a;
    clients = c;
    this.audit = audit;
    sessions = s;
  }

  public record UserStatus(@NotBlank String status, boolean confirmed) {}

  public record ClientInput(
      String id,
      @NotBlank String name,
      @NotBlank String type,
      List<String> redirectUris,
      Set<String> scopes,
      boolean confirmed) {}

  public record Enabled(boolean enabled, boolean confirmed) {}

  public record Confirm(boolean confirmed) {}

  private int size(int n) {
    return Math.min(100, Math.max(1, n));
  }

  private int offset(int page, int size) {
    if (page < 1 || page > 1000000) throw new ApiException(400, "VALIDATION_ERROR");
    return (page - 1) * size;
  }

  private void confirm(boolean value) {
    if (!value) throw new ApiException(400, "VALIDATION_ERROR");
  }

  @GetMapping("/users")
  public Object users(
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size) {
    size = size(size);
    if (q.length() > 254) throw new ApiException(400, "VALIDATION_ERROR");
    String pattern = "%" + q.toLowerCase(Locale.ROOT) + "%";
    var ids =
        db.queryForList(
            "select u.id from id_user u join identity_email e on e.user_id=u.id where"
                + " lower(u.nickname) like ? or e.normalized like ? order by u.created_at desc"
                + " limit ? offset ?",
            String.class,
            pattern,
            pattern,
            size,
            offset(page, size));
    return Map.of(
        "items",
        ids.stream().map(accounts::get).toList(),
        "total",
        db.queryForObject(
            "select count(*) from id_user u join identity_email e on e.user_id=u.id where"
                + " lower(u.nickname) like ? or e.normalized like ?",
            Long.class,
            pattern,
            pattern),
        "page",
        page,
        "size",
        size);
  }

  @GetMapping("/users/{id}")
  public Object user(@PathVariable String id) {
    return accounts.get(id);
  }

  @Transactional
  @PatchMapping("/users/{id}/status")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void userStatus(Principal p, @PathVariable String id, @Valid @RequestBody UserStatus r) {
    confirm(r.confirmed);
    var u = accounts.get(id);
    if (!Set.of("ACTIVE", "DISABLED").contains(r.status)
        || p.getName().equals(id)
        || "ADMIN".equals(u.get("role"))) throw new ApiException(400, "VALIDATION_ERROR");
    db.update("update id_user set status=? where id=?", r.status, id);
    if ("DISABLED".equals(r.status)) {
      sessions.invalidate(id, null);
      sessions.revokeTokens(id);
    }
    audit.record(p.getName(), id, "USER_STATUS", "SUCCESS");
  }

  @GetMapping("/applications")
  public Object clients(
      @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
    size = size(size);
    return Map.of(
        "items",
        clients.list(offset(page, size), size),
        "total",
        db.queryForObject("select count(*) from oauth2_registered_client", Long.class),
        "page",
        page,
        "size",
        size);
  }

  @PostMapping("/applications")
  @ResponseStatus(HttpStatus.CREATED)
  public Object create(Principal p, @Valid @RequestBody ClientInput r) {
    confirm(r.confirmed);
    return clients.upsert(p.getName(), r.id, r.name, r.type, r.redirectUris, r.scopes, true);
  }

  @PutMapping("/applications/{id}")
  public Object update(Principal p, @PathVariable String id, @Valid @RequestBody ClientInput r) {
    confirm(r.confirmed);
    return clients.upsert(p.getName(), id, r.name, r.type, r.redirectUris, r.scopes, false);
  }

  @PatchMapping("/applications/{id}/status")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void status(Principal p, @PathVariable String id, @RequestBody Enabled r) {
    confirm(r.confirmed);
    clients.status(p.getName(), id, r.enabled);
  }

  @PostMapping("/applications/{id}/secret")
  public Object reset(Principal p, @PathVariable String id, @RequestBody Confirm r) {
    confirm(r.confirmed);
    return clients.reset(p.getName(), id);
  }

  @GetMapping("/audit")
  public Object audit(
      @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) {
    size = size(size);
    return Map.of(
        "items",
        db.queryForList(
            "select id,actor,target,action,result,created_at from audit_event order by id desc"
                + " limit ? offset ?",
            size,
            offset(page, size)),
        "total",
        db.queryForObject("select count(*) from audit_event", Long.class),
        "page",
        page,
        "size",
        size);
  }
}
