package com.leadorbit.web;

import com.leadorbit.billing.QuotaService;
import com.leadorbit.config.MetaProperties;
import com.leadorbit.meta.CreativeTemplates;
import com.leadorbit.meta.MetaDemoSupport;
import com.leadorbit.meta.MetaGraphClient;
import com.leadorbit.meta.MetaLaunchService;
import com.leadorbit.meta.MetaOAuthService;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.MetaConnectionStore;
import com.leadorbit.store.UserStore;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.view.RedirectView;

@RestController
public class MetaApiController {

  private final MetaOAuthService oauth;
  private final MetaGraphClient graph;
  private final MetaConnectionStore connections;
  private final MetaLaunchService launch;
  private final OrgAccessService access;
  private final UserStore users;
  private final QuotaService quotas;
  private final MetaProperties metaProps;
  private final String frontendUrl;

  public MetaApiController(
      MetaOAuthService oauth,
      MetaGraphClient graph,
      MetaConnectionStore connections,
      MetaLaunchService launch,
      OrgAccessService access,
      UserStore users,
      QuotaService quotas,
      MetaProperties metaProps,
      @Value("${leadorbit.frontend-url:http://127.0.0.1:34127}") String frontendUrl) {
    this.oauth = oauth;
    this.graph = graph;
    this.connections = connections;
    this.launch = launch;
    this.access = access;
    this.users = users;
    this.quotas = quotas;
    this.metaProps = metaProps;
    this.frontendUrl = frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
  }

  @GetMapping("/api/v1/orgs/{orgId}/meta/status")
  public Map<String, Object> status(@PathVariable String orgId) {
    access.requireMembership(orgId);
    var pub = connections.toPublic(orgId);
    boolean demo =
        metaProps.demoConnectEnabled()
            || connections
                .findSecrets(orgId)
                .map(c -> MetaDemoSupport.isDemoToken(c.accessToken()))
                .orElse(false);
    Map<String, Object> item = new HashMap<>();
    item.put("connection", pub);
    item.put("setupHints", oauth.setupHints());
    item.put("connected", pub.connected());
    item.put("demoMode", demo);
    item.put(
        "demoModeAvailable",
        metaProps.demoConnectEnabled() && !metaProps.platformAppReady());
    return Map.of("item", item);
  }

  @PostMapping("/api/v1/orgs/{orgId}/meta/oauth/start")
  public Map<String, Object> start(@PathVariable String orgId) {
    String userId = access.requireRole(orgId, "owner", "admin");
    String nonce = MetaConnectionStore.newNonce();
    if (metaProps.demoConnectEnabled()) {
      connections.savePending(nonce, orgId, userId, MetaDemoSupport.DEMO_TOKEN);
      users.audit(orgId, userId, "meta.oauth.start.demo", "nonce=" + nonce);
      String pickUrl = frontendUrl + "/app/" + orgId + "/meta?step=pick&nonce=" + nonce;
      return Map.of(
          "status",
          "demo",
          "detail",
          "Meta app credentials not set — using local demo connect (no Facebook login).",
          "url",
          pickUrl,
          "nonce",
          nonce,
          "demoMode",
          true,
          "setupHints",
          oauth.setupHints());
    }
    String state = orgId + "." + nonce;
    connections.savePending(nonce, orgId, userId, "");
    users.audit(orgId, userId, "meta.oauth.start", "nonce=" + nonce);
    return oauth.buildStartUrl(state);
  }

  @GetMapping("/api/v1/meta/oauth/callback")
  public RedirectView callback(
      @RequestParam(required = false) String code,
      @RequestParam(required = false) String state,
      @RequestParam(required = false) String error,
      @RequestParam(name = "error_description", required = false) String errorDescription)
      throws Exception {
    if (state == null || !state.contains(".")) {
      return new RedirectView(frontendUrl + "/login?error=invalid_state");
    }
    String[] parts = state.split("\\.", 2);
    String orgId = parts[0];
    String nonce = parts[1];
    String base = frontendUrl + "/app/" + orgId + "/meta";
    if (error != null) {
      return new RedirectView(
          base
              + "?error="
              + java.net.URLEncoder.encode(
                  errorDescription == null ? error : errorDescription,
                  java.nio.charset.StandardCharsets.UTF_8));
    }
    if (code == null || code.isBlank()) {
      return new RedirectView(base + "?error=missing_code");
    }
    var shortLived = oauth.exchangeCode(code);
    if (!shortLived.ok()) {
      return new RedirectView(
          base
              + "?error="
              + java.net.URLEncoder.encode(
                  shortLived.error(), java.nio.charset.StandardCharsets.UTF_8));
    }
    var longLived = oauth.exchangeLongLived(shortLived.accessToken());
    String token = longLived.ok() ? longLived.accessToken() : shortLived.accessToken();
    connections.savePending(nonce, orgId, "oauth", token);
    return new RedirectView(base + "?step=pick&nonce=" + nonce);
  }

  @GetMapping({
    "/api/v1/orgs/{orgId}/meta/assets",
    "/api/v1/orgs/{orgId}/meta/oauth/assets"
  })
  public Map<String, Object> assets(
      @PathVariable String orgId,
      @RequestParam(required = false) String nonce,
      @RequestParam(required = false) String adAccountId,
      @RequestParam(required = false) String pageId)
      throws Exception {
    // OAuth return may land without JWT; a matching pending nonce authorizes asset listing.
    if (nonce != null && !nonce.isBlank()) {
      connections
          .loadPending(nonce)
          .filter(p -> orgId.equals(p.get("orgId")))
          .orElseThrow(() -> new IllegalArgumentException("OAuth session expired"));
    } else {
      access.requireMembership(orgId);
    }
    String token = resolveToken(orgId, nonce);
    if (MetaDemoSupport.isDemoToken(token)) {
      if (adAccountId != null || pageId != null) {
        Map<String, Object> body = new HashMap<>();
        body.put("pixels", adAccountId == null ? List.of() : MetaDemoSupport.pixels());
        body.put("leadForms", pageId == null ? List.of() : MetaDemoSupport.leadForms());
        body.put("pixelError", null);
        body.put("leadFormError", null);
        body.put("demoMode", true);
        return body;
      }
      return Map.of(
          "adAccounts",
          MetaDemoSupport.adAccounts(),
          "pages",
          MetaDemoSupport.pages().stream().map(p -> Map.of("id", p.id(), "name", p.name())).toList(),
          "demoMode",
          true);
    }
    if (adAccountId != null || pageId != null) {
      String formToken = token;
      String pageTokenError = null;
      if (pageId != null) {
        var pageTok = graph.resolvePageAccessToken(token, pageId);
        if (pageTok.isPresent()) {
          formToken = pageTok.get();
        } else {
          pageTokenError = "Page access token unavailable — reconnect Connect Meta";
        }
      }
      List<MetaGraphClient.NamedId> pixels =
          adAccountId == null ? List.of() : graph.listPixels(token, adAccountId);
      List<MetaGraphClient.NamedId> forms =
          pageId == null ? List.of() : graph.listLeadForms(formToken, pageId);
      Map<String, Object> body = new HashMap<>();
      body.put("pixels", pixels);
      body.put("leadForms", forms);
      body.put(
          "pixelError",
          pixels.isEmpty()
              ? "No Pixels on this ad account. Paste Pixel ID and Save."
              : null);
      body.put(
          "leadFormError",
          pageId == null
              ? null
              : pageTokenError != null
                  ? pageTokenError
                  : forms.isEmpty()
                      ? "No Instant Forms on this Page. Create one in Meta Ads Manager."
                      : null);
      return body;
    }
    return Map.of(
        "adAccounts",
        graph.listAdAccounts(token),
        "pages",
        graph.listPages(token).stream()
            .map(p -> Map.of("id", p.id(), "name", p.name()))
            .toList());
  }

  @PostMapping("/api/v1/orgs/{orgId}/meta/oauth/complete")
  public Map<String, Object> complete(
      @PathVariable String orgId, @RequestBody Map<String, String> body) {
    String userId = access.requireRole(orgId, "owner", "admin");
    String nonce = body.get("nonce");
    String adAccountId = body.get("adAccountId");
    String pageId = body.get("pageId");
    String pixelId = body.get("pixelId");
    String leadGenFormId = body.get("leadGenFormId");
    var pending =
        connections
            .loadPending(nonce)
            .orElseThrow(() -> new IllegalArgumentException("OAuth session expired"));
    if (!orgId.equals(pending.get("orgId"))) {
      throw new IllegalArgumentException("OAuth session org mismatch");
    }
    String token = pending.get("accessToken");
    if (token == null || token.isBlank()) {
      throw new IllegalArgumentException("OAuth token not ready");
    }
    connections.upsert(
        orgId, token, adAccountId, pageId, pixelId, leadGenFormId, Instant.now().plusSeconds(60L * 60 * 24 * 55));
    connections.clearPending(orgId);
    users.audit(orgId, userId, "meta.oauth.complete", "adAccount=" + adAccountId);
    return Map.of("item", connections.toPublic(orgId));
  }

  @PatchMapping("/api/v1/orgs/{orgId}/meta/connection")
  public Map<String, Object> patchConnection(
      @PathVariable String orgId, @RequestBody Map<String, String> body) {
    String userId = access.requireRole(orgId, "owner", "admin");
    connections.updateLeadAssets(orgId, body.get("pixelId"), body.get("leadGenFormId"));
    users.audit(orgId, userId, "meta.connection.patch", "pixel/form update");
    return Map.of("item", connections.toPublic(orgId));
  }

  @PostMapping("/api/v1/orgs/{orgId}/meta/oauth/disconnect")
  public Map<String, Object> disconnect(@PathVariable String orgId) {
    String userId = access.requireRole(orgId, "owner", "admin");
    connections.disconnect(orgId);
    users.audit(orgId, userId, "meta.oauth.disconnect", "disconnected");
    return Map.of("ok", true);
  }

  @GetMapping("/api/v1/meta/creative-templates")
  public Map<String, Object> creativeTemplates() {
    return Map.of("items", CreativeTemplates.catalog());
  }

  @PostMapping("/api/v1/orgs/{orgId}/meta/launch")
  public ResponseEntity<Map<String, Object>> launch(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) throws Exception {
    String userId = access.requireRole(orgId, "owner", "admin", "manager");
    String action = String.valueOf(body.getOrDefault("action", "prepare"));
    if ("prepare".equals(action)) {
      Map<String, Object> plan = launch.prepare(orgId, body);
      users.audit(orgId, userId, "meta.launch.prepare", String.valueOf(plan.get("name")));
      return ResponseEntity.ok(Map.of("item", Map.of("status", "prepared", "plan", plan)));
    }
    if ("approve".equals(action)) {
      quotas.assertCanLaunchCampaign(orgId);
      @SuppressWarnings("unchecked")
      Map<String, Object> plan =
          body.get("plan") instanceof Map<?, ?> m
              ? (Map<String, Object>) m
              : Map.of();
      Map<String, Object> result = launch.approve(orgId, new HashMap<>(plan));
      result.put("item", result);
      users.audit(orgId, userId, "meta.launch.approve", String.valueOf(result.get("metaCampaignId")));
      return ResponseEntity.ok(result);
    }
    throw new IllegalArgumentException("action must be prepare or approve");
  }

  @GetMapping("/api/v1/orgs/{orgId}/meta/insights")
  public Map<String, Object> insights(
      @PathVariable String orgId, @RequestParam(required = false) String datePreset)
      throws Exception {
    access.requireMembership(orgId);
    var conn =
        connections
            .findSecrets(orgId)
            .orElseThrow(() -> new IllegalArgumentException("Meta not connected"));
    if (conn.adAccountId() == null || conn.adAccountId().isBlank()) {
      throw new IllegalArgumentException("Ad account not selected");
    }
    if (MetaDemoSupport.isDemoToken(conn.accessToken())) {
      return Map.of(
          "items",
          List.of(MetaDemoSupport.sampleInsightRow()),
          "datePreset",
          datePreset == null ? "last_30d" : datePreset,
          "demoMode",
          true);
    }
    var root = graph.getInsights(conn.accessToken(), conn.adAccountId(), datePreset);
    java.util.List<Map<String, Object>> items = new java.util.ArrayList<>();
    for (var n : root.path("data")) {
      Map<String, Object> row = new java.util.LinkedHashMap<>();
      row.put("campaignId", n.path("campaign_id").asText());
      row.put("campaignName", n.path("campaign_name").asText());
      row.put("spend", n.path("spend").asText("0"));
      row.put("impressions", n.path("impressions").asText("0"));
      row.put("clicks", n.path("clicks").asText("0"));
      row.put("ctr", n.path("ctr").asText("0"));
      row.put("cpc", n.path("cpc").asText("0"));
      String leads = "0";
      String cpl = null;
      for (var a : n.path("actions")) {
        if ("lead".equals(a.path("action_type").asText())
            || "onsite_conversion.lead_grouped".equals(a.path("action_type").asText())) {
          leads = a.path("value").asText("0");
        }
      }
      for (var a : n.path("cost_per_action_type")) {
        if ("lead".equals(a.path("action_type").asText())
            || "onsite_conversion.lead_grouped".equals(a.path("action_type").asText())) {
          cpl = a.path("value").asText(null);
        }
      }
      row.put("leads", leads);
      row.put("cpl", cpl);
      row.put("source", "meta_insights");
      items.add(row);
    }
    users.audit(orgId, access.requireUser().id(), "meta.insights.fetch", "n=" + items.size());
    return Map.of("items", items, "datePreset", datePreset == null ? "last_30d" : datePreset);
  }

  @PostMapping("/api/v1/orgs/{orgId}/meta/token/refresh")
  public Map<String, Object> refreshToken(@PathVariable String orgId) {
    String userId = access.requireRole(orgId, "owner", "admin");
    var conn =
        connections
            .findSecrets(orgId)
            .orElseThrow(() -> new IllegalArgumentException("Meta not connected"));
    if (MetaDemoSupport.isDemoToken(conn.accessToken())) {
      Instant expires = Instant.now().plusSeconds(60L * 60 * 24 * 55);
      connections.upsert(
          orgId,
          conn.accessToken(),
          conn.adAccountId(),
          conn.pageId(),
          conn.pixelId(),
          conn.leadGenFormId(),
          expires);
      users.audit(orgId, userId, "meta.token.refresh.demo", "ok");
      return Map.of("ok", true, "demoMode", true, "tokenExpiresAt", expires.toString());
    }
    var exchanged = oauth.exchangeLongLived(conn.accessToken());
    if (!exchanged.ok()) {
      return Map.of(
          "ok",
          false,
          "error",
          exchanged.error() == null ? "Token refresh failed" : exchanged.error());
    }
    java.time.Instant expires =
        exchanged.expiresIn() == null
            ? conn.tokenExpiresAt()
            : java.time.Instant.now().plusSeconds(exchanged.expiresIn());
    connections.upsert(
        orgId,
        exchanged.accessToken(),
        conn.adAccountId(),
        conn.pageId(),
        conn.pixelId(),
        conn.leadGenFormId(),
        expires);
    users.audit(orgId, userId, "meta.token.refresh", "ok");
    return Map.of("ok", true, "tokenExpiresAt", expires == null ? null : expires.toString());
  }

  private String resolveToken(String orgId, String nonce) {
    if (nonce != null && !nonce.isBlank()) {
      return connections
          .loadPending(nonce)
          .filter(p -> orgId.equals(p.get("orgId")))
          .map(p -> p.get("accessToken"))
          .filter(t -> t != null && !t.isBlank())
          .orElseThrow(() -> new IllegalArgumentException("OAuth token not ready"));
    }
    return connections
        .findSecrets(orgId)
        .map(MetaConnectionStore.Connection::accessToken)
        .orElseThrow(() -> new IllegalArgumentException("OAuth token not ready — reconnect Connect Meta"));
  }
}
