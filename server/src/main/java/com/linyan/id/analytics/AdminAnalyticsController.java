package com.linyan.id.analytics;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/analytics")
public class AdminAnalyticsController {
  private final AdminAnalyticsService analytics;

  public AdminAnalyticsController(AdminAnalyticsService analytics) {
    this.analytics = analytics;
  }

  @GetMapping("/user-heatmap")
  public Object userHeatmap(
      @RequestParam(defaultValue = "calendar") String mode,
      @RequestParam(defaultValue = "active") String metric,
      @RequestParam(required = false) String range,
      @RequestParam(required = false) String tz,
      @RequestParam(defaultValue = "false") boolean refresh) {
    return analytics.userHeatmap(
        mode, metric, range == null ? (mode.equals("weekly") ? "30d" : "26w") : range, tz, refresh);
  }
}
