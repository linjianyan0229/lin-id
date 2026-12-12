package com.linyan.id.grants;

import com.linyan.id.audit.AuditService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.authorization.*;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;

public class ConsentStore implements OAuth2AuthorizationConsentService {
  private final JdbcOAuth2AuthorizationConsentService delegate;
  private final AuditService audit;

  public ConsentStore(JdbcTemplate db, RegisteredClientRepository clients, AuditService audit) {
    delegate = new JdbcOAuth2AuthorizationConsentService(db, clients);
    this.audit = audit;
  }

  public void save(OAuth2AuthorizationConsent c) {
    delegate.save(c);
    audit.record(c.getPrincipalName(), c.getRegisteredClientId(), "CONSENT_GRANTED", "SUCCESS");
  }

  public void remove(OAuth2AuthorizationConsent c) {
    delegate.remove(c);
  }

  public OAuth2AuthorizationConsent findById(String client, String user) {
    return delegate.findById(client, user);
  }
}
