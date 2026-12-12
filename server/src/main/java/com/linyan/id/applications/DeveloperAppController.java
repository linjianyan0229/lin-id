package com.linyan.id.applications;

import com.linyan.id.account.Accounts;
import com.linyan.id.audit.AuditService;
import com.linyan.id.authentication.RateLimits;
import com.linyan.id.common.ApiException;
import java.security.Principal;
import java.time.Duration;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1")
public class DeveloperAppController {
  private final Accounts accounts;
  private final Clients clients;
  private final AppIconService icons;
  private final RateLimits limits;
  private final AuditService audit;

  public DeveloperAppController(
      Accounts accounts,
      Clients clients,
      AppIconService icons,
      RateLimits limits,
      AuditService audit) {
    this.accounts = accounts;
    this.clients = clients;
    this.icons = icons;
    this.limits = limits;
    this.audit = audit;
  }

  public record Status(boolean enabled, boolean confirmed) {}

  private void verified(String id) {
    accounts.requireActive(id, true);
  }

  @GetMapping("/apps/{clientId}/icon")
  public ResponseEntity<byte[]> icon(@PathVariable String clientId) {
    var data = icons.loadIcon(clientId);
    return ResponseEntity.ok()
        .contentType(MediaType.parseMediaType(data.contentType()))
        .header("X-Content-Type-Options", "nosniff")
        .header("Content-Security-Policy", "default-src 'none'")
        .cacheControl(CacheControl.maxAge(Duration.ofDays(1)).cachePublic())
        .body(data.bytes());
  }

  @GetMapping("/account/apps")
  public Object list(Principal p) {
    accounts.requireActive(p.getName(), false);
    return clients.accountApps(p.getName());
  }

  @PostMapping("/account/apps")
  public ResponseEntity<?> create(Principal p, @RequestBody Clients.UserAppInput input) {
    verified(p.getName());
    limits.hit("app-create:" + p.getName(), 20, 3600);
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(clients.createForUser(p.getName(), input));
  }

  @GetMapping("/account/apps/{clientId}")
  public Object get(Principal p, @PathVariable String clientId) {
    accounts.requireActive(p.getName(), false);
    return clients.getOwned(p.getName(), clientId);
  }

  @PutMapping("/account/apps/{clientId}")
  public Object update(
      Principal p, @PathVariable String clientId, @RequestBody Clients.UserAppInput input) {
    verified(p.getName());
    return clients.updateForUser(p.getName(), clientId, input);
  }

  @PostMapping(
      value = "/account/apps/{clientId}/icon",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public Object upload(
      Principal p, @PathVariable String clientId, @RequestPart("file") MultipartFile file) {
    verified(p.getName());
    limits.hit("app-icon:" + p.getName(), 30, 3600);
    var icon = icons.validate(file);
    clients.updateIconForUser(p.getName(), clientId, icon.bytes(), icon.contentType());
    return Map.of("iconUrl", clients.getOwned(p.getName(), clientId).get("iconUrl"));
  }

  @DeleteMapping("/account/apps/{clientId}/icon")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void deleteIcon(Principal p, @PathVariable String clientId) {
    verified(p.getName());
    clients.deleteIconForUser(p.getName(), clientId);
  }

  @PostMapping("/account/apps/{clientId}/secret")
  public Object reset(
      Principal p, @PathVariable String clientId, @RequestBody Map<String, Boolean> body) {
    verified(p.getName());
    if (!Boolean.TRUE.equals(body.get("confirmed")))
      throw new ApiException(400, "VALIDATION_ERROR");
    return clients.resetForUser(p.getName(), clientId);
  }

  @PatchMapping("/account/apps/{clientId}/status")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void status(Principal p, @PathVariable String clientId, @RequestBody Status body) {
    verified(p.getName());
    if (!body.confirmed()) throw new ApiException(400, "VALIDATION_ERROR");
    clients.statusForUser(p.getName(), clientId, body.enabled());
  }

  @DeleteMapping("/account/apps/{clientId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(
      Principal p,
      @PathVariable String clientId,
      @RequestParam(defaultValue = "false") boolean confirmed) {
    verified(p.getName());
    if (!confirmed) throw new ApiException(400, "VALIDATION_ERROR");
    clients.deleteForUser(p.getName(), clientId);
  }
}
