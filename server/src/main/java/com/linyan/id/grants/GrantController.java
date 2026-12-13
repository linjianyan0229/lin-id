package com.linyan.id.grants;

import com.linyan.id.account.Accounts;
import com.linyan.id.analytics.GrantUsageService;
import com.linyan.id.applications.Clients;
import com.linyan.id.audit.AuditService;
import com.linyan.id.common.ApiException;
import java.security.Principal;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.authorization.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class GrantController {
  private final JdbcTemplate db;
  private final Clients clients;
  private final Accounts accounts;
  private final OAuth2AuthorizationConsentService consents;
  private final AuditService audit;
  private final GrantUsageService grantUsage;

  public GrantController(
      JdbcTemplate db,
      Clients c,
      Accounts a,
      OAuth2AuthorizationConsentService s,
      AuditService audit,
      GrantUsageService grantUsage) {
    this.db = db;
    clients = c;
    accounts = a;
    consents = s;
    this.audit = audit;
    this.grantUsage = grantUsage;
  }

  @GetMapping("/consent")
  public Object consent(Principal p, @RequestParam String clientId, @RequestParam String scope) {
    accounts.requireActive(p.getName(), true);
    var c = clients.findByClientId(clientId);
    if (c == null) throw new ApiException(404, "NOT_FOUND");
    Set<String> requested = new LinkedHashSet<>(Arrays.asList(scope.split(" ")));
    if (!c.getScopes().containsAll(requested)) throw new ApiException(400, "VALIDATION_ERROR");
    var prior = consents.findById(c.getId(), p.getName());
    var metadata =
        db.queryForList(
            "select homepage_url,icon_updated_at from client_metadata where client_id=?", clientId);
    var app = metadata.isEmpty() ? Map.<String, Object>of() : metadata.get(0);
    Object updated = app.get("icon_updated_at");
    long version = updated instanceof java.sql.Timestamp t ? t.getTime() : 0L;
    return Map.of(
        "clientId",
        clientId,
        "name",
        c.getClientName(),
        "scopes",
        requested,
        "previousScopes",
        prior == null ? Set.of() : prior.getScopes(),
        "homepageUrl",
        Objects.toString(app.get("homepage_url"), ""),
        "iconUrl",
        updated == null ? "" : "/api/v1/apps/" + clientId + "/icon?v=" + version);
  }

  @GetMapping("/account/grants")
  public Object list(Principal p) {
    return db.queryForList(
        "select"
            + " c.client_id,c.client_name,g.authorities,g.granted_at,m.homepage_url,m.icon_updated_at,"
            + " coalesce(u.access_count_30d,0) access_count_30d,u.last_accessed_at from"
            + " oauth2_authorization_consent g join oauth2_registered_client c on"
            + " c.id=g.registered_client_id left join client_metadata m on m.client_id=c.client_id"
            + " left join (select client_id,count(*) access_count_30d,max(created_at)"
            + " last_accessed_at from app_access_event where user_id=? and"
            + " created_at>=now()-interval '30 days' and created_at<=now() group by client_id) u on"
            + " u.client_id=c.client_id where g.principal_name=? order by c.client_name",
        p.getName(),
        p.getName());
  }

  @GetMapping("/account/grants/usage")
  public Object usage(
      Principal p,
      @RequestParam(defaultValue = "30d") String range,
      @RequestParam(required = false) String clientId,
      @RequestParam(required = false) String tz) {
    return grantUsage.usage(p.getName(), range, clientId, tz);
  }

  @Transactional
  @DeleteMapping("/account/grants/{clientId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void revoke(Principal p, @PathVariable String clientId) {
    var c = clients.raw(clientId);
    db.update(
        "delete from oauth2_authorization_consent where registered_client_id=? and"
            + " principal_name=?",
        c.getId(),
        p.getName());
    db.update(
        "delete from oauth2_authorization where registered_client_id=? and principal_name=?",
        c.getId(),
        p.getName());
    audit.record(p.getName(), clientId, "GRANT_REVOKED", "SUCCESS");
  }
}
