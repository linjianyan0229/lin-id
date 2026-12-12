package com.linyan.id.authentication;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.linyan.id.common.ApiException;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.*;
import org.springframework.web.filter.OncePerRequestFilter;

public class TurnstileLoginFilter extends OncePerRequestFilter {
  private final TurnstileService turnstile;
  private final ObjectMapper json;

  public TurnstileLoginFilter(TurnstileService turnstile, ObjectMapper json) {
    this.turnstile = turnstile;
    this.json = json;
  }

  protected void doFilterInternal(
      HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    if ("POST".equals(req.getMethod()) && "/api/v1/auth/login".equals(req.getRequestURI())) {
      try {
        String token = req.getParameter("turnstileToken");
        turnstile.verify(
            "login",
            token == null || token.isBlank() ? req.getParameter("cf-turnstile-response") : token,
            req.getRemoteAddr());
      } catch (ApiException e) {
        res.setStatus(e.status);
        res.setContentType("application/json");
        json.writeValue(
            res.getWriter(),
            Map.of(
                "code", e.code, "requestId", Objects.toString(req.getAttribute("requestId"), "")));
        return;
      }
    }
    chain.doFilter(req, res);
  }
}
