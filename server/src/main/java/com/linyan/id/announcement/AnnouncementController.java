package com.linyan.id.announcement;

import com.linyan.id.announcement.AnnouncementService.*;
import com.linyan.id.common.ApiException;
import java.security.Principal;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class AnnouncementController {
  private final AnnouncementService announcements;

  public AnnouncementController(AnnouncementService announcements) {
    this.announcements = announcements;
  }

  @GetMapping("/announcements")
  public Object active(@RequestParam(defaultValue = "ALL") Placement placement) {
    return announcements.listActive(placement);
  }

  @GetMapping("/admin/announcements")
  public Object list(
      @RequestParam(defaultValue = "ALL") Filter filter,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "20") int size) {
    return announcements.listAdmin(filter, page, size);
  }

  @PostMapping("/admin/announcements")
  @ResponseStatus(HttpStatus.CREATED)
  public View create(Principal p, @RequestBody Input input) {
    return announcements.save(p.getName(), null, input);
  }

  @PutMapping("/admin/announcements/{id}")
  public View update(Principal p, @PathVariable String id, @RequestBody Input input) {
    return announcements.save(p.getName(), id, input);
  }

  public record Status(Boolean active, boolean confirmed) {}

  @PatchMapping("/admin/announcements/{id}/status")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void status(Principal p, @PathVariable String id, @RequestBody Status change) {
    if (!change.confirmed || change.active == null) throw new ApiException(400, "VALIDATION_ERROR");
    announcements.setStatus(p.getName(), id, change.active);
  }

  @DeleteMapping("/admin/announcements/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(Principal p, @PathVariable String id, @RequestParam boolean confirmed) {
    if (!confirmed) throw new ApiException(400, "VALIDATION_ERROR");
    announcements.delete(p.getName(), id);
  }
}
