package com.leadorbit.web;

import com.leadorbit.meta.MetaTargetingAdapter;
import com.leadorbit.security.OrgAccessService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/orgs/{orgId}/meta-targeting")
public class MetaTargetingApiController {

  private final OrgAccessService access;
  private final MetaTargetingAdapter adapter;

  public MetaTargetingApiController(OrgAccessService access, MetaTargetingAdapter adapter) {
    this.access = access;
    this.adapter = adapter;
  }

  @PostMapping("/adapt")
  public Map<String, Object> adapt(
      @PathVariable String orgId, @RequestBody Map<String, Object> body, HttpServletRequest request)
      throws Exception {
    access.requireOrgAccess(orgId);
    String audienceJson = String.valueOf(body.getOrDefault("audienceJson", "{}"));
    boolean approve = Boolean.TRUE.equals(body.get("approvePolygonConversion"));
    return adapter.adapt(audienceJson, approve);
  }
}
