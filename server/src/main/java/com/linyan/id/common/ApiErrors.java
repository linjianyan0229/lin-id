package com.linyan.id.common;

import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
public class ApiErrors {
  private Map<String, Object> body(String code, HttpServletRequest req) {
    return Map.of("code", code, "requestId", Objects.toString(req.getAttribute("requestId"), ""));
  }

  @ExceptionHandler(ApiException.class)
  ResponseEntity<?> known(ApiException e, HttpServletRequest req) {
    return ResponseEntity.status(e.status).body(body(e.code, req));
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  ResponseEntity<?> invalid(MethodArgumentNotValidException e, HttpServletRequest req) {
    return ResponseEntity.badRequest().body(body("VALIDATION_ERROR", req));
  }

  @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
  ResponseEntity<?> uploadTooLarge(
      org.springframework.web.multipart.MaxUploadSizeExceededException e, HttpServletRequest req) {
    String uri = req.getRequestURI();
    String code = uri.contains("/account/avatar") ? "AVATAR_TOO_LARGE" : "ICON_TOO_LARGE";
    if (uri.contains("/admin/games/")) {
      if (uri.endsWith("/media/cover")) code = "GAME_COVER_TOO_LARGE";
      if (uri.endsWith("/media/icon")) code = "GAME_ICON_TOO_LARGE";
    }
    return ResponseEntity.badRequest().body(body(code, req));
  }

  @ExceptionHandler({
    IllegalArgumentException.class,
    org.springframework.http.converter.HttpMessageNotReadableException.class,
    org.springframework.web.bind.MissingServletRequestParameterException.class,
    org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class
  })
  ResponseEntity<?> bad(Exception e, HttpServletRequest req) {
    return ResponseEntity.badRequest().body(body("VALIDATION_ERROR", req));
  }

  @ExceptionHandler(DataIntegrityViolationException.class)
  ResponseEntity<?> conflict(Exception e, HttpServletRequest req) {
    return ResponseEntity.status(409).body(body("CONFLICT", req));
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<?> unexpected(Exception e, HttpServletRequest req) {
    LoggerFactory.getLogger(ApiErrors.class)
        .error(
            "Request failed: id={}, type={}",
            req.getAttribute("requestId"),
            e.getClass().getSimpleName());
    return ResponseEntity.status(500).body(body("INTERNAL_ERROR", req));
  }
}
