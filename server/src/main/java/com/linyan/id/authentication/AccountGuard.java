package com.linyan.id.authentication;

import com.linyan.id.account.Accounts;
import com.linyan.id.common.ApiException;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

public class AccountGuard extends OncePerRequestFilter {
  private final Accounts accounts;
  private final boolean protocol;

  public AccountGuard(Accounts accounts, boolean protocol) {
    this.accounts = accounts;
    this.protocol = protocol;
  }

  protected boolean shouldNotFilter(HttpServletRequest req) {
    return protocol && !req.getRequestURI().equals("/oauth2/authorize");
  }

  protected void doFilterInternal(
      HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    var a = SecurityContextHolder.getContext().getAuthentication();
    if (a != null && a.isAuthenticated() && !"anonymousUser".equals(a.getName()))
      try {
        accounts.requireActive(
            a.getName(), protocol && req.getRequestURI().equals("/oauth2/authorize"));
      } catch (ApiException e) {
        if ("EMAIL_UNVERIFIED".equals(e.code)) {
          res.sendRedirect("/account?verify=required");
          return;
        }
        SecurityContextHolder.clearContext();
        if (req.getSession(false) != null) req.getSession(false).invalidate();
        res.setStatus(401);
        res.setContentType("application/json");
        res.getWriter().write("{\"code\":\"AUTH_REQUIRED\"}");
        return;
      }
    chain.doFilter(req, res);
  }
}
