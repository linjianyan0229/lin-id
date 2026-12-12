package com.linyan.id.status;

import com.linyan.id.audit.AuditService;
import com.linyan.id.authentication.RateLimits;
import java.security.Principal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class StatusController {
  private final ServiceStatusService status;
  private final RateLimits limits;
  private final AuditService audit;

  public StatusController(ServiceStatusService status, RateLimits limits, AuditService audit) {
    this.status = status;
    this.limits = limits;
    this.audit = audit;
  }

  @GetMapping("/status")
  public StatusOverview overview(@RequestParam(defaultValue = "24h") String range) {
    return status.overview(range);
  }

  @PostMapping("/admin/status/check")
  public StatusOverview check(Principal p) {
    limits.hit("status:" + p.getName(), 10, 300);
    status.probeAndRecord();
    audit.record(p.getName(), "status", "STATUS_CHECKED", "SUCCESS");
    return status.overview("24h");
  }
}
