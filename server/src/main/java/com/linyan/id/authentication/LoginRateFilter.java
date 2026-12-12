package com.linyan.id.authentication;

import com.linyan.id.common.ApiException;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;

public class LoginRateFilter extends OncePerRequestFilter {
  private final RateLimits limits;

  public LoginRateFilter(RateLimits limits) {
    this.limits = limits;
  }

  protected void doFilterInternal(
      HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    if ("POST".equals(req.getMethod()) && "/api/v1/auth/login".equals(req.getRequestURI()))
      try {
        limits.hit("login-ip:" + req.getRemoteAddr(), 60, 900);
        String email = req.getParameter("email");
        limits.hit(
            "login-account:"
                + (email == null ? "" : email.strip().toLowerCase(java.util.Locale.ROOT)),
            15,
            900);
      } catch (ApiException e) {
        res.setStatus(429);
        res.setContentType("application/json");
        res.getWriter().write("{\"code\":\"RATE_LIMITED\"}");
        return;
      }
    chain.doFilter(req, res);
  }
}
