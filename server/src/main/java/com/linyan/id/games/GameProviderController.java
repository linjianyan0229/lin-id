package com.linyan.id.games;

import com.linyan.id.account.Accounts;
import com.linyan.id.authentication.RateLimits;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/games")
public class GameProviderController {
  private final GameService games;
  private final GameLaunchService launches;
  private final RateLimits limits;

  GameProviderController(GameService games, GameLaunchService launches, RateLimits limits) {
    this.games = games;
    this.launches = launches;
    this.limits = limits;
  }

  private GameRecord authenticate(HttpServletRequest req, String operation, int max) {
    String prefix = "game:" + operation + ":";
    limits.hit(prefix + "ip:" + req.getRemoteAddr(), max, 60);
    String id = Objects.toString(req.getHeader("X-Linyan-Game-Id"), "");
    String secret = Objects.toString(req.getHeader("X-Linyan-Platform-Secret"), "");
    String auth = req.getHeader("Authorization");
    if (auth != null) {
      id = "";
      secret = "";
      if (auth.regionMatches(true, 0, "Basic ", 0, 6)) {
        try {
          var pair =
              new String(Base64.getDecoder().decode(auth.substring(6)), StandardCharsets.UTF_8)
                  .split(":", 2);
          if (pair.length == 2) {
            id = pair[0];
            secret = pair[1];
          }
        } catch (IllegalArgumentException ignored) {
          /* Same failure path and password cost. */
        }
      }
    }
    limits.hit(prefix + "id:" + Accounts.hash(id), max, 60);
    return games.authenticateProvider(id, secret);
  }

  @PostMapping("/provider/verify")
  public Object verify(HttpServletRequest req) {
    return games.verifyProvider(authenticate(req, "verify", 30));
  }

  @PostMapping("/tickets/exchange")
  public Object exchange(HttpServletRequest req, @RequestBody Map<String, String> body) {
    return launches.exchangeTicket(authenticate(req, "exchange", 300), body.get("ticket"));
  }

  @PostMapping("/players/ack")
  public Object ack(HttpServletRequest req, @RequestBody Map<String, String> body) {
    launches.ack(authenticate(req, "ack", 300), body.get("openId"), body.get("providerPlayerId"));
    return Map.of("ok", true);
  }
}
