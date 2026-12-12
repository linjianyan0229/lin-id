package com.linyan.id.grants;

import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.authentication.*;

public final class ConsentDecisions {
  private ConsentDecisions() {}

  public static void validate(
      OAuth2AuthorizationConsentAuthenticationContext context,
      OAuth2AuthorizationService authorizations) {
    OAuth2AuthorizationConsentAuthenticationToken decision = context.getAuthentication();
    if (decision.getScopes().isEmpty()
        || "deny".equals(decision.getAdditionalParameters().get("decision"))) {
      var request = context.getAuthorizationRequest();
      authorizations.remove(context.getAuthorization());
      var errorRequest =
          new OAuth2AuthorizationCodeRequestAuthenticationToken(
              request.getAuthorizationUri(),
              context.getRegisteredClient().getClientId(),
              (Authentication) decision.getPrincipal(),
              request.getRedirectUri(),
              request.getState(),
              request.getScopes(),
              Map.of());
      throw new OAuth2AuthorizationCodeRequestAuthenticationException(
          new OAuth2Error("access_denied"), errorRequest);
    }
  }
}
