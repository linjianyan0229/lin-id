package com.linyan.id.games;

import com.linyan.id.authentication.RateLimits;
import java.security.Principal;
import java.util.*;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/games")
public class GameController {
  private final GameCatalog catalog;
  private final GameMediaService media;
  private final GameLaunchService launches;
  private final RateLimits limits;

  GameController(
      GameCatalog catalog, GameMediaService media, GameLaunchService launches, RateLimits limits) {
    this.catalog = catalog;
    this.media = media;
    this.launches = launches;
    this.limits = limits;
  }

  @GetMapping
  public Object list(
      Principal p,
      @RequestParam(defaultValue = "") String category,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "24") int size) {
    return catalog.list(p == null ? null : p.getName(), false, category, q, page, size);
  }

  @GetMapping("/{slug}")
  public Object detail(Principal p, @PathVariable String slug) {
    return catalog.detail(p == null ? null : p.getName(), slug, false);
  }

  @GetMapping("/{slug}/media/{kind}")
  public ResponseEntity<byte[]> image(
      Authentication a, @PathVariable String slug, @PathVariable String kind) {
    boolean admin =
        a != null
            && a.getAuthorities().stream().anyMatch(r -> r.getAuthority().equals("ROLE_ADMIN"));
    return media.load(slug, kind, admin);
  }

  @PostMapping("/{slug}/launch")
  public Object launch(Principal p, @PathVariable String slug) {
    limits.hit("game-launch:" + p.getName(), 30, 60);
    return launches.launch(p.getName(), slug);
  }

  @PostMapping("/{slug}/sessions/{launchId}/end")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void end(
      Principal p,
      @PathVariable String slug,
      @PathVariable String launchId,
      @RequestBody(required = false) Map<String, String> body) {
    launches.endSession(
        p.getName(),
        slug,
        launchId,
        body == null ? "USER_EXIT" : Objects.toString(body.get("reason"), "USER_EXIT"));
  }
}
