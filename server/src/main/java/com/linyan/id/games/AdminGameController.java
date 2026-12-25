package com.linyan.id.games;

import jakarta.validation.Valid;
import java.security.Principal;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/admin/games")
public class AdminGameController {
  private final GameService games;
  private final GameCatalog catalog;
  private final GameMediaService media;

  AdminGameController(GameService games, GameCatalog catalog, GameMediaService media) {
    this.games = games;
    this.catalog = catalog;
    this.media = media;
  }

  record Change(boolean confirmed, String status) {}

  @GetMapping("/docs-meta")
  public Object docs() {
    return catalog.docsMeta();
  }

  @GetMapping
  public Object list(
      @RequestParam(defaultValue = "ALL") String status,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size) {
    return catalog.list(null, true, status, q, page, size);
  }

  @GetMapping("/{id}")
  public Object detail(@PathVariable String id) {
    return catalog.detail(null, id, true);
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public Object create(Principal p, @Valid @RequestBody GameService.Input input) {
    return games.save(p.getName(), null, input);
  }

  @PutMapping("/{id}")
  public Object edit(
      Principal p, @PathVariable String id, @Valid @RequestBody GameService.Input input) {
    return games.save(p.getName(), id, input);
  }

  @PostMapping("/{id}/secret")
  public Object rotate(Principal p, @PathVariable String id, @RequestBody Change body) {
    GameService.confirm(body.confirmed);
    return games.rotate(p.getName(), id);
  }

  @PostMapping("/{id}/verify")
  public Object verify(Principal p, @PathVariable String id, @RequestBody Change body) {
    GameService.confirm(body.confirmed);
    return games.verifyIntegration(p.getName(), id);
  }

  @PatchMapping("/{id}/status")
  public Object status(Principal p, @PathVariable String id, @RequestBody Change body) {
    GameService.confirm(body.confirmed);
    return games.updateStatus(p.getName(), id, body.status);
  }

  @PostMapping("/{id}/media/{kind}")
  public Object upload(
      Principal p,
      @PathVariable String id,
      @PathVariable String kind,
      @RequestParam(required = false) MultipartFile file,
      @RequestParam(defaultValue = "false") boolean confirmed) {
    GameService.confirm(confirmed);
    if (file == null) throw new com.linyan.id.common.ApiException(400, "GAME_MEDIA_INVALID");
    detail(id);
    media.update(p.getName(), id, kind, file);
    return detail(id);
  }

  @DeleteMapping("/{id}/media/{kind}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void remove(
      Principal p,
      @PathVariable String id,
      @PathVariable String kind,
      @RequestParam boolean confirmed) {
    GameService.confirm(confirmed);
    detail(id);
    media.update(p.getName(), id, kind, null);
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(Principal p, @PathVariable String id, @RequestParam boolean confirmed) {
    GameService.confirm(confirmed);
    games.delete(p.getName(), id);
  }
}
