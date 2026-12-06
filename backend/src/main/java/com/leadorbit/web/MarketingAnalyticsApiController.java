package com.leadorbit.web;

import com.leadorbit.analytics.MarketingAnalyticsService;
import com.leadorbit.security.OrgAccessService;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/orgs/{orgId}/marketing-analytics")
public class MarketingAnalyticsApiController {

  private final OrgAccessService access;
  private final MarketingAnalyticsService analytics;

  public MarketingAnalyticsApiController(
      OrgAccessService access, MarketingAnalyticsService analytics) {
    this.access = access;
    this.analytics = analytics;
  }

  @GetMapping
  public Map<String, Object> dashboard(@PathVariable String orgId) {
    access.requireMembership(orgId);
    return analytics.dashboard(orgId);
  }
}
