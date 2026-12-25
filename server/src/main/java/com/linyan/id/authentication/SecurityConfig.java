package com.linyan.id.authentication;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.linyan.id.account.Accounts;
import com.linyan.id.analytics.AppAccessRecorder;
import com.linyan.id.applications.Clients;
import com.linyan.id.audit.AuditService;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.source.*;
import com.nimbusds.jose.proc.SecurityContext;
import java.net.URI;
import java.nio.file.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.authorization.*;
import org.springframework.security.oauth2.server.authorization.authentication.*;
import org.springframework.security.oauth2.server.authorization.client.*;
import org.springframework.security.oauth2.server.authorization.config.annotation.web.configuration.OAuth2AuthorizationServerConfiguration;
import org.springframework.security.oauth2.server.authorization.config.annotation.web.configurers.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.oauth2.server.authorization.context.AuthorizationServerContextHolder;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.token.*;
import org.springframework.security.web.*;
import org.springframework.security.web.authentication.*;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.*;
import org.springframework.security.web.savedrequest.*;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;

@Configuration
public class SecurityConfig {
  @Bean
  PasswordEncoder passwordEncoder() {
    return new org.springframework.security.crypto.password.DelegatingPasswordEncoder(
        "bcrypt", Map.of("bcrypt", new BCryptPasswordEncoder(12)));
  }

  @Bean
  HttpSessionRequestCache requestCache() {
    var cache = new HttpSessionRequestCache();
    cache.setRequestMatcher(
        r -> "GET".equals(r.getMethod()) && r.getRequestURI().equals("/oauth2/authorize"));
    return cache;
  }

  @Bean
  AuthorizationServerSettings settings(@Value("${id.issuer}") String issuer) {
    return AuthorizationServerSettings.builder().issuer(issuer).build();
  }

  @Bean
  JwtDecoder jwtDecoder(JWKSource<SecurityContext> keys) {
    return OAuth2AuthorizationServerConfiguration.jwtDecoder(keys);
  }

  @Bean
  OAuth2AuthorizationService authorizations(JdbcTemplate db, Clients clients, Accounts accounts) {
    var jdbc = new JdbcOAuth2AuthorizationService(db, clients);
    return new OAuth2AuthorizationService() {
      public void save(OAuth2Authorization a) {
        jdbc.save(a);
      }

      public void remove(OAuth2Authorization a) {
        jdbc.remove(a);
      }

      public OAuth2Authorization findById(String id) {
        return jdbc.findById(id);
      }

      public OAuth2Authorization findByToken(String token, OAuth2TokenType type) {
        var a = jdbc.findByToken(token, type);
        if (a != null) {
          try {
            accounts.requireActive(a.getPrincipalName(), true);
            var c = clients.findById(a.getRegisteredClientId());
            if (c == null || !clients.enabled(c.getClientId())) return null;
          } catch (com.linyan.id.common.ApiException e) {
            return null;
          }
        }
        return a;
      }
    };
  }

  @Bean
  OAuth2AuthorizationConsentService consents(JdbcTemplate db, Clients clients, AuditService audit) {
    return new com.linyan.id.grants.ConsentStore(db, clients, audit);
  }

  @Bean
  OAuth2TokenCustomizer<JwtEncodingContext> claims(Accounts accounts, AppAccessRecorder recorder) {
    return context -> {
      String id = context.getPrincipal().getName();
      var u = accounts.get(id);
      context.getClaims().subject(id);
      var scopes = context.getAuthorizedScopes();
      if (scopes.contains("profile"))
        context
            .getClaims()
            .claim("name", u.get("nickname"))
            .claim(
                "picture", context.getAuthorizationServerContext().getIssuer() + u.get("avatar"));
      if (scopes.contains("email"))
        context
            .getClaims()
            .claim("email", u.get("email"))
            .claim("email_verified", u.get("verified"));
      if (OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType())
          && context.getRegisteredClient() != null)
        recorder.record(id, context.getRegisteredClient().getClientId(), "TOKEN_ISSUED");
    };
  }

  @Bean
  @Order(1)
  SecurityFilterChain protocol(
      HttpSecurity http,
      Accounts accounts,
      Clients clients,
      AppAccessRecorder recorder,
      HttpSessionRequestCache cache,
      OAuth2AuthorizationService authorizations)
      throws Exception {
    var server = OAuth2AuthorizationServerConfigurer.authorizationServer();
    http.securityMatcher(server.getEndpointsMatcher())
        .with(
            server,
            c ->
                c.authorizationEndpoint(
                        a ->
                            a.consentPage("/consent")
                                .authenticationProviders(
                                    providers ->
                                        providers.forEach(
                                            p -> {
                                              if (p
                                                  instanceof
                                                  OAuth2AuthorizationConsentAuthenticationProvider
                                                          cp)
                                                cp.setAuthorizationConsentCustomizer(
                                                    ctx ->
                                                        com.linyan.id.grants.ConsentDecisions
                                                            .validate(ctx, authorizations));
                                              if (p
                                                  instanceof
                                                  OAuth2AuthorizationCodeRequestAuthenticationProvider
                                                          provider)
                                                provider.setAuthenticationValidator(
                                                    new OAuth2AuthorizationCodeRequestAuthenticationValidator()
                                                        .andThen(
                                                            ctx -> {
                                                              OAuth2AuthorizationCodeRequestAuthenticationToken
                                                                  token = ctx.getAuthentication();
                                                              if (!ctx.getRegisteredClient()
                                                                  .getRedirectUris()
                                                                  .contains(token.getRedirectUri()))
                                                                throw new OAuth2AuthorizationCodeRequestAuthenticationException(
                                                                    new OAuth2Error(
                                                                        "invalid_request"),
                                                                    null);
                                                              if (token.getState() == null
                                                                  || token.getState().isBlank()
                                                                  || (!(token
                                                                              .getAdditionalParameters()
                                                                              .get("nonce")
                                                                          instanceof String nonce)
                                                                      || nonce.isBlank())
                                                                  || !"S256"
                                                                      .equals(
                                                                          token
                                                                              .getAdditionalParameters()
                                                                              .get(
                                                                                  "code_challenge_method")))
                                                                throw new OAuth2AuthorizationCodeRequestAuthenticationException(
                                                                    new OAuth2Error(
                                                                        "invalid_request",
                                                                        "S256 PKCE is required",
                                                                        null),
                                                                    token);
                                                            }));
                                            })))
                    .oidc(
                        o ->
                            o.userInfoEndpoint(
                                u ->
                                    u.userInfoMapper(
                                        ctx -> {
                                          var a = ctx.getAuthorization();
                                          var user = accounts.get(a.getPrincipalName());
                                          Map<String, Object> info = new LinkedHashMap<>();
                                          info.put("sub", user.get("id"));
                                          if (a.getAccessToken()
                                              .getToken()
                                              .getScopes()
                                              .contains("profile")) {
                                            info.put("name", user.get("nickname"));
                                            var issuerContext =
                                                AuthorizationServerContextHolder.getContext();
                                            info.put(
                                                "picture",
                                                issuerContext != null
                                                        && issuerContext.getIssuer() != null
                                                    ? issuerContext.getIssuer() + user.get("avatar")
                                                    : a.getAccessToken()
                                                        .getClaims()
                                                        .get("picture"));
                                          }
                                          if (a.getAccessToken()
                                              .getToken()
                                              .getScopes()
                                              .contains("email")) {
                                            info.put("email", user.get("email"));
                                            info.put("email_verified", user.get("verified"));
                                          }
                                          try {
                                            var client =
                                                clients.findById(a.getRegisteredClientId());
                                            if (client != null)
                                              recorder.record(
                                                  a.getPrincipalName(),
                                                  client.getClientId(),
                                                  "USERINFO");
                                          } catch (RuntimeException e) {
                                            org.slf4j.LoggerFactory.getLogger(SecurityConfig.class)
                                                .warn(
                                                    "Access event client lookup failed ({})",
                                                    e.getClass().getSimpleName());
                                          }
                                          return new OidcUserInfo(info);
                                        }))));
    http.oauth2ResourceServer(r -> r.jwt(Customizer.withDefaults()))
        .authorizeHttpRequests(a -> a.anyRequest().authenticated())
        .requestCache(c -> c.requestCache(cache))
        .exceptionHandling(
            e ->
                e.defaultAuthenticationEntryPointFor(
                    new LoginUrlAuthenticationEntryPoint("/login"),
                    new MediaTypeRequestMatcher(MediaType.TEXT_HTML)))
        .addFilterAfter(new AccountGuard(accounts, true), SecurityContextHolderFilter.class);
    return http.build();
  }

  @Bean
  @Order(2)
  SecurityFilterChain gameProvider(HttpSecurity http) throws Exception {
    // Exact paths avoid shadowing /games/provider/launch if a slug is named "provider".
    String[] endpoints = {
      "/api/v1/games/provider/verify", "/api/v1/games/tickets/exchange", "/api/v1/games/players/ack"
    };
    return http.securityMatcher(endpoints)
        .sessionManagement(
            s ->
                s.sessionCreationPolicy(
                    org.springframework.security.config.http.SessionCreationPolicy.STATELESS))
        .csrf(c -> c.ignoringRequestMatchers(endpoints))
        .authorizeHttpRequests(a -> a.anyRequest().permitAll())
        .build();
  }

  @Bean
  @Order(3)
  SecurityFilterChain platform(
      HttpSecurity http,
      Accounts accounts,
      RateLimits limits,
      TurnstileService turnstile,
      AuditService audit,
      HttpSessionRequestCache cache,
      ObjectMapper json,
      @Value("${id.origin}") String origin)
      throws Exception {
    var csrf = new HttpSessionCsrfTokenRepository();
    var handler = new CsrfTokenRequestAttributeHandler();
    http.csrf(c -> c.csrfTokenRepository(csrf).csrfTokenRequestHandler(handler))
        .requestCache(c -> c.requestCache(cache))
        .authorizeHttpRequests(
            a ->
                a.requestMatchers("/api/v1/admin/**")
                    .hasRole("ADMIN")
                    .requestMatchers(
                        "/api/v1/account/**",
                        "/api/v1/consent",
                        "/api/v1/games/*/launch",
                        "/api/v1/games/*/sessions/*/end")
                    .authenticated()
                    .anyRequest()
                    .permitAll());
    http.formLogin(
        f ->
            f.loginPage("/login")
                .loginProcessingUrl("/api/v1/auth/login")
                .usernameParameter("email")
                .passwordParameter("password")
                .successHandler(
                    (req, res, auth) -> {
                      audit.record(auth.getName(), auth.getName(), "LOGIN", "SUCCESS");
                      var saved = cache.getRequest(req, res);
                      String next = "/account";
                      if (saved != null) {
                        URI u = URI.create(saved.getRedirectUrl());
                        URI expected = URI.create(origin);
                        if (Objects.equals(u.getHost(), expected.getHost())
                            && u.getPort() == expected.getPort()
                            && "/oauth2/authorize".equals(u.getPath()))
                          next =
                              u.getRawPath()
                                  + (u.getRawQuery() == null ? "" : "?" + u.getRawQuery());
                      }
                      res.setContentType("application/json");
                      json.writeValue(res.getWriter(), Map.of("next", next));
                    })
                .failureHandler(
                    (req, res, e) -> {
                      audit.record(null, null, "LOGIN", "FAILURE");
                      res.setStatus(401);
                      res.setContentType("application/json");
                      json.writeValue(res.getWriter(), Map.of("code", "INVALID_CREDENTIALS"));
                    }));
    http.logout(
        l ->
            l.logoutUrl("/api/v1/auth/logout")
                .logoutSuccessHandler(
                    (req, res, a) -> {
                      if (a != null) audit.record(a.getName(), a.getName(), "LOGOUT", "SUCCESS");
                      res.setStatus(204);
                    }));
    http.exceptionHandling(
        e ->
            e.authenticationEntryPoint(
                    (req, res, x) -> {
                      res.setStatus(401);
                      res.setContentType("application/json");
                      res.getWriter().write("{\"code\":\"AUTH_REQUIRED\"}");
                    })
                .accessDeniedHandler(
                    (req, res, x) -> {
                      res.setStatus(403);
                      res.setContentType("application/json");
                      res.getWriter()
                          .write(
                              x instanceof CsrfException
                                  ? "{\"code\":\"CSRF_INVALID\"}"
                                  : "{\"code\":\"ACCESS_DENIED\"}");
                    }));
    http.addFilterAfter(new AccountGuard(accounts, false), SecurityContextHolderFilter.class)
        .addFilterBefore(new LoginRateFilter(limits), UsernamePasswordAuthenticationFilter.class)
        .addFilterAfter(new TurnstileLoginFilter(turnstile, json), LoginRateFilter.class);
    return http.build();
  }
}
