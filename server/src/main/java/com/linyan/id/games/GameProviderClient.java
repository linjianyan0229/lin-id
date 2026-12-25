package com.linyan.id.games;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.fasterxml.jackson.databind.*;
import com.linyan.id.common.ApiException;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class GameProviderClient {
  private final HttpClient client =
      HttpClient.newBuilder()
          .followRedirects(HttpClient.Redirect.NEVER)
          .connectTimeout(Duration.ofSeconds(3))
          .build();
  private final SafeExternalUrlValidator guard;
  private final ObjectMapper json;
  private final URI origin;

  GameProviderClient(
      SafeExternalUrlValidator guard, ObjectMapper json, @Value("${id.origin}") URI origin) {
    this.guard = guard;
    this.json = json;
    this.origin = origin;
  }

  // Bound both the streamed bytes (including chunked responses) and the full exchange time.
  private static class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
    private final HttpResponse.BodySubscriber<byte[]> sink =
        HttpResponse.BodySubscribers.ofByteArray();
    private Flow.Subscription subscription;
    private int remaining = 64 * 1024;

    public CompletionStage<byte[]> getBody() {
      return sink.getBody();
    }

    public void onSubscribe(Flow.Subscription s) {
      subscription = s;
      sink.onSubscribe(s);
    }

    public void onNext(List<ByteBuffer> chunks) {
      for (ByteBuffer b : chunks) {
        if (b.remaining() > remaining) {
          subscription.cancel();
          sink.onError(new IOException("Response too large"));
          return;
        }
        remaining -= b.remaining();
      }
      sink.onNext(chunks);
    }

    public void onComplete() {
      sink.onComplete();
    }

    public void onError(Throwable e) {
      sink.onError(e);
    }
  }

  private HttpResponse<byte[]> send(HttpRequest.Builder builder) {
    var req = builder.timeout(Duration.ofSeconds(5)).build();
    guard.assertSafeOutbound(req.uri());
    var result = client.sendAsync(req, h -> new LimitedBody());
    try {
      return result.get(5, TimeUnit.SECONDS);
    } catch (Exception e) {
      result.cancel(true);
      if (e instanceof InterruptedException) Thread.currentThread().interrupt();
      throw failed();
    }
  }

  private boolean allowedSource(String source, URI launch) {
    if (source.equals("*")) return true;
    if (source.equalsIgnoreCase("'self'"))
      return SafeExternalUrlValidator.sameOrigin(origin, launch);
    try {
      URI candidate = URI.create(source);
      return candidate.getRawUserInfo() == null
          && SafeExternalUrlValidator.sameOrigin(origin, candidate);
    } catch (IllegalArgumentException ignored) {
      return false;
    }
  }

  String probeFramePolicy(URI launch) {
    HttpResponse<byte[]> r;
    try {
      r = send(HttpRequest.newBuilder(launch).method("HEAD", HttpRequest.BodyPublishers.noBody()));
      if (r.statusCode() == 405) r = send(HttpRequest.newBuilder(launch).GET());
    } catch (ApiException e) {
      if (e.status == 400) throw e;
      return "UNKNOWN";
    }
    if (r.statusCode() < 200 || r.statusCode() >= 400) return "UNKNOWN";
    for (String x : r.headers().allValues("X-Frame-Options")) {
      String value = x.toUpperCase(Locale.ROOT);
      if (value.contains("DENY")
          || value.contains("SAMEORIGIN") && !SafeExternalUrlValidator.sameOrigin(origin, launch))
        return "BLOCKED";
    }
    for (String policy : r.headers().allValues("Content-Security-Policy")) {
      for (String d : policy.split("[;,]")) {
        String[] words = d.strip().split("\\s+");
        if (words[0].equalsIgnoreCase("frame-ancestors")
            && (Arrays.asList(words).contains("'none'")
                || Arrays.stream(words).skip(1).noneMatch(v -> allowedSource(v, launch))))
          return "BLOCKED";
      }
    }
    return "ALLOWED";
  }

  static ApiException failed() {
    return new ApiException(502, "GAME_HANDSHAKE_FAILED");
  }

  JsonNode postSigned(GameRecord game, String rawKey, Map<String, Object> data) {
    URI uri = guard.validateUrl(game.authEndpointUrl(), false);
    long ts = Instant.now().getEpochSecond();
    String nonce = UUID.randomUUID().toString();
    var payload = new LinkedHashMap<>(data);
    payload.put("gameId", game.platformGameId());
    payload.put("slug", game.slug());
    payload.put("timestamp", ts);
    try {
      String body = json.writeValueAsString(payload);
      var req =
          HttpRequest.newBuilder(uri)
              .header("Content-Type", "application/json")
              .header("X-Linyan-Game-Id", game.platformGameId())
              .header("X-Linyan-Timestamp", Long.toString(ts))
              .header("X-Linyan-Nonce", nonce)
              .POST(HttpRequest.BodyPublishers.ofString(body, UTF_8));
      if ("BEARER_KEY".equals(game.authMode())) req.header("Authorization", "Bearer " + rawKey);
      else {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(rawKey.getBytes(UTF_8), "HmacSHA256"));
        byte[] sig = mac.doFinal((ts + "." + nonce + "." + body).getBytes(UTF_8));
        req.header("X-Linyan-Signature", "v1=" + HexFormat.of().formatHex(sig));
      }
      var response = send(req);
      if (response.statusCode() != 200) throw failed();
      JsonNode result = json.readTree(response.body());
      if (!Boolean.TRUE.equals(result.path("ok").booleanValue())) throw failed();
      return result;
    } catch (ApiException e) {
      throw e;
    } catch (Exception e) {
      throw failed();
    }
  }
}
