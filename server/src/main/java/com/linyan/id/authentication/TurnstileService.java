package com.linyan.id.authentication;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.linyan.id.audit.AuditService;
import com.linyan.id.common.ApiException;
import com.linyan.id.settings.SystemSettingsService;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class TurnstileService {
  private final SystemSettingsService settings;
  private final AuditService audit;
  private final ObjectMapper json;
  private final URI verifyUrl;
  private final HttpClient client =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

  public TurnstileService(
      SystemSettingsService settings,
      AuditService audit,
      ObjectMapper json,
      @Value("${id.turnstile.verify-url}") String verifyUrl) {
    this.settings = settings;
    this.audit = audit;
    this.json = json;
    this.verifyUrl = URI.create(verifyUrl);
  }

  private String encode(String v) {
    return URLEncoder.encode(v, StandardCharsets.UTF_8);
  }

  public void verify(String action, String token, String remoteIp) {
    var cfg = settings.turnstile();
    if (!cfg.enabled() || !cfg.protects(action)) return;
    if (token == null || token.isBlank() || token.length() > 2048)
      throw new ApiException(400, "CAPTCHA_REQUIRED");
    try {
      var req =
          HttpRequest.newBuilder(verifyUrl)
              .timeout(Duration.ofSeconds(5))
              .header("Content-Type", "application/x-www-form-urlencoded")
              .POST(
                  HttpRequest.BodyPublishers.ofString(
                      "secret="
                          + encode(cfg.secretKey())
                          + "&response="
                          + encode(token)
                          + "&remoteip="
                          + encode(remoteIp == null ? "" : remoteIp)))
              .build();
      var response = client.send(req, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() != 200 || response.body().length() > 65536)
        throw new ApiException(503, "CAPTCHA_UNAVAILABLE");
      var body = json.readTree(response.body());
      String received = body.path("action").asText("");
      if (!body.path("success").asBoolean(false)
          || (!received.isBlank() && !received.equals(action))) {
        audit.record(null, action, "CAPTCHA_FAILED", "FAILURE");
        throw new ApiException(400, "CAPTCHA_FAILED");
      }
    } catch (ApiException e) {
      if ("CAPTCHA_UNAVAILABLE".equals(e.code)) audit.record(null, action, e.code, "FAILURE");
      throw e;
    } catch (Exception e) {
      audit.record(null, action, "CAPTCHA_UNAVAILABLE", "FAILURE");
      if (e instanceof InterruptedException) Thread.currentThread().interrupt();
      throw new ApiException(503, "CAPTCHA_UNAVAILABLE");
    }
  }
}
