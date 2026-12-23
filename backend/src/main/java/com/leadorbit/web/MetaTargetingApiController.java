package com.leadorbit.web;

import com.leadorbit.meta.MetaDemoSupport;
import com.leadorbit.meta.MetaGraphClient;
import com.leadorbit.meta.MetaTargetingAdapter;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.MetaConnectionStore;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/orgs/{orgId}/meta-targeting")
public class MetaTargetingApiController {

  private final OrgAccessService access;
  private final MetaTargetingAdapter adapter;
  private final MetaConnectionStore connections;
  private final MetaGraphClient graph;

  public MetaTargetingApiController(
      OrgAccessService access,
      MetaTargetingAdapter adapter,
      MetaConnectionStore connections,
      MetaGraphClient graph) {
    this.access = access;
    this.adapter = adapter;
    this.connections = connections;
    this.graph = graph;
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

  /** Search Meta detailed-targeting interests for the connected ad account. */
  @GetMapping("/interests")
  public Map<String, Object> interests(@PathVariable String orgId, @RequestParam String q)
      throws Exception {
    access.requireOrgAccess(orgId);
    String query = q == null ? "" : q.trim();
    if (query.length() < 2 || query.length() > 80) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Type at least 2 characters to search interests");
    }
    MetaConnectionStore.Connection conn =
        connections
            .findSecrets(orgId)
            .orElseThrow(
                () ->
                    new ResponseStatusException(
                        HttpStatus.BAD_REQUEST, "Connect Meta to search detailed targeting"));
    if (conn.accessToken() == null
        || conn.accessToken().isBlank()
        || MetaDemoSupport.isDemoToken(conn.accessToken())) {
      throw new ResponseStatusException(
          HttpStatus.BAD_REQUEST, "Connect a live Meta ad account to search detailed targeting");
    }
    List<Map<String, Object>> items = graph.searchInterests(conn.accessToken(), query);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("items", items);
    return out;
  }
}
