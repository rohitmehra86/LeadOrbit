package com.leadorbit.web;

import com.leadorbit.billing.QuotaService;
import com.leadorbit.config.MetaProductionValidator;
import com.leadorbit.config.MetaProperties;
import com.leadorbit.meta.CreativeTemplates;
import com.leadorbit.meta.InsufficientMetaPermissionException;
import com.leadorbit.meta.MetaDemoSupport;
import com.leadorbit.meta.MetaGraphClient;
import com.leadorbit.meta.MetaLaunchService;
import com.leadorbit.meta.MetaLeadgenSubscriptionService;
import com.leadorbit.meta.MetaOAuthService;
import com.leadorbit.security.AuthorizationService;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.MetaConnectionStore;
import com.leadorbit.store.UserStore;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.view.RedirectView;

@RestController
public class MetaApiController {

  private final MetaOAuthService oauth;
  private final MetaGraphClient graph;
  private final MetaConnectionStore connections;
  private final MetaLaunchService launch;
  private final MetaLeadgenSubscriptionService leadgenSubscriptions;
  private final OrgAccessService access;
  private final AuthorizationService authz;
  private final UserStore users;
  private final QuotaService quotas;
  private final MetaProperties metaProps;
  private final MetaProductionValidator metaGate;
  private final com.leadorbit.meta.MetaResultsCache resultsCache;
  private final String frontendUrl;

  public MetaApiController(
      MetaOAuthService oauth,
      MetaGraphClient graph,
      MetaConnectionStore connections,
      MetaLaunchService launch,
      MetaLeadgenSubscriptionService leadgenSubscriptions,
      OrgAccessService access,
      AuthorizationService authz,
      UserStore users,
      QuotaService quotas,
      MetaProperties metaProps,
      MetaProductionValidator metaGate,
      com.leadorbit.meta.MetaResultsCache resultsCache,
      @Value("${leadorbit.frontend-url:http://127.0.0.1:34127}") String frontendUrl) {
    this.oauth = oauth;
    this.graph = graph;
    this.connections = connections;
    this.launch = launch;
    this.leadgenSubscriptions = leadgenSubscriptions;
    this.access = access;
    this.authz = authz;
    this.users = users;
    this.quotas = quotas;
    this.metaProps = metaProps;
    this.metaGate = metaGate;
    this.resultsCache = resultsCache;
    this.frontendUrl =
        frontendUrl.endsWith("/") ? frontendUrl.substring(0, frontendUrl.length() - 1) : frontendUrl;
  }

  @GetMapping("/api/v1/orgs/{orgId}/meta/status")
  public Map<String, Object> status(@PathVariable String orgId) {
    authz.requirePermission(orgId, "integrations.view");
    var pub = connections.toPublic(orgId);
    // leadgen subscription fields are on PublicConnection; also expose nested map for UI
    boolean demo = metaGate.allowDemoConnect() || pub.demoMode();
    Map<String, Object> item = new HashMap<>();
    item.put("connection", pub);
    item.put("setupHints", oauth.setupHints());
    item.put("connected", pub.connected());
    item.put("tokenUnreadable", pub.tokenUnreadable());
    item.put("demoMode", demo);
    item.put("demoModeAvailable", metaGate.allowDemoConnect());
    item.put(
        "billingNotice",
        "Your advertising campaigns run through your own Meta Ad Account. Meta bills your account directly. LeadOrbit does not collect your advertising spend.");
    item.put("platformAppReady", metaGate.isLiveMetaReady());
    item.put("optional", true);
    if (pub.tokenUnreadable()) {
      item.put(
          "reconnectRequired",
          "Stored Meta tokens cannot be decrypted with the current TOKEN_ENCRYPTION_KEY. Disconnect and reconnect Meta (or restore the original encryption key on the server).");
    }
    item.put("leadgenSubscription", leadgenSubscriptions.statusMap(orgId, null));
    item.put(
        "leadIntegrationReady",
        pub.connected()
            && !pub.tokenUnreadable()
            && MetaLeadgenSubscriptionService.STATUS_SUBSCRIBED.equals(
                pub.leadgenSubscriptionStatus()));
    return Map.of("item", item);
  }

  @GetMapping("/api/v1/orgs/{orgId}/meta/leadgen-subscription")
  public Map<String, Object> leadgenSubscriptionStatus(@PathVariable String orgId) {
    authz.requirePermission(orgId, "integrations.view");
    return Map.of("item", leadgenSubscriptions.statusMap(orgId, null));
  }

  @PostMapping("/api/v1/orgs/{orgId}/meta/leadgen-subscription/retry")
  public Map<String, Object> retryLeadgenSubscription(@PathVariable String orgId) {
    String userId = authz.requireAuthenticatedPermission(orgId, "integrations.manage").userId();
    try {
      return Map.of("item", leadgenSubscriptions.retrySubscription(orgId, userId));
    } catch (InsufficientMetaPermissionException e) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, e.getMessage());
    } catch (IllegalStateException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
    }
  }

  @PostMapping("/api/v1/orgs/{orgId}/meta/leadgen-subscription/verify")
  public Map<String, Object> verifyLeadgenSubscription(@PathVariable String orgId) {
    authz.requireAuthenticatedPermission(orgId, "integrations.manage");
    try {
      return Map.of("item", leadgenSubscriptions.verifySubscription(orgId));
    } catch (IllegalStateException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
    }
  }

  @PostMapping("/api/v1/orgs/{orgId}/meta/oauth/start")
  public Map<String, Object> start(@PathVariable String orgId) {
    String userId = authz.requireAuthenticatedPermission(orgId, "ad_accounts.connect").userId();
    String nonce = MetaConnectionStore.newNonce();
    if (metaGate.allowDemoConnect()) {
      connections.createPendingWithToken(
          nonce, orgId, userId, MetaDemoSupport.DEMO_TOKEN, "demo");
      users.audit(orgId, userId, "meta.oauth.start.demo", "nonce=" + nonce);
      String pickUrl = frontendUrl + "/app/" + orgId + "/meta?step=pick&nonce=" + nonce;
      return Map.of(
          "status",
          "demo",
          "detail",
          "Meta app credentials not set — using isolated demo connect (no Facebook login).",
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
    connections.createPending(nonce, orgId, userId);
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
      return redirectError(base, errorDescription == null ? error : errorDescription);
    }
    if (code == null || code.isBlank()) {
      return redirectError(base, "missing_code");
    }

    MetaConnectionStore.PendingOAuth pending;
    try {
      pending = connections.requireValidPending(nonce, orgId);
    } catch (IllegalArgumentException ex) {
      return redirectError(base, ex.getMessage());
    }

    var shortLived = oauth.exchangeCode(code);
    if (!shortLived.ok()) {
      return redirectError(base, shortLived.error() == null ? "token_exchange_failed" : shortLived.error());
    }
    var longLived = oauth.exchangeLongLived(shortLived.accessToken());
    if (!longLived.ok()) {
      // Do not silently treat short-lived as a successful long-lived connection.
      return redirectError(
          base,
          "long_lived_exchange_failed: "
              + (longLived.error() == null ? "retry Connect Meta" : longLived.error()));
    }

    Instant tokenExpires =
        longLived.expiresIn() == null
            ? Instant.now().plusSeconds(60L * 60 * 24 * 55)
            : Instant.now().plusSeconds(longLived.expiresIn());
    try {
      connections.attachTokenToPending(
          nonce, orgId, longLived.accessToken(), "long_lived", tokenExpires);
    } catch (IllegalArgumentException ex) {
      return redirectError(base, ex.getMessage());
    }
    users.audit(
        orgId,
        pending.userId(),
        "meta.oauth.callback",
        "long_lived attached; initiator preserved");
    return new RedirectView(base + "?step=pick&nonce=" + nonce);
  }

  @GetMapping({
    "/api/v1/orgs/{orgId}/meta/assets",
    "/api/v1/orgs/{orgId}/meta/oauth/assets"
  })
  public Map<String, Object> assets(
      @PathVariable String orgId,
      @RequestParam(required = false) String nonce,
      @RequestParam(required = false) String businessId,
      @RequestParam(required = false) String adAccountId,
      @RequestParam(required = false) String pageId)
      throws Exception {
    if (nonce != null && !nonce.isBlank()) {
      connections.requireValidPending(nonce, orgId);
    } else {
      authz.requirePermission(orgId, "integrations.view");
    }
    String token = resolveToken(orgId, nonce);
    if (MetaDemoSupport.isDemoToken(token)) {
      Map<String, Object> demo = new HashMap<>();
      demo.put("demoMode", true);
      demo.put("businesses", List.of(Map.of("id", "biz_demo_1", "name", "LeadOrbit Demo Business")));
      if (adAccountId != null || pageId != null) {
        demo.put("pixels", adAccountId == null ? List.of() : MetaDemoSupport.pixels());
        demo.put("leadForms", pageId == null ? List.of() : MetaDemoSupport.leadForms());
        demo.put(
            "instagramAccounts",
            pageId == null
                ? List.of()
                : List.of(Map.of("id", "ig_demo_1", "name", "leadorbit_demo")));
        demo.put("pixelError", null);
        demo.put("leadFormError", null);
        return demo;
      }
      demo.put("adAccounts", MetaDemoSupport.adAccounts());
      demo.put(
          "pages",
          MetaDemoSupport.pages().stream().map(p -> Map.of("id", p.id(), "name", p.name())).toList());
      return demo;
    }

    if (adAccountId != null || pageId != null) {
      String formToken = token;
      String pageTokenError = null;
      if (pageId != null) {
        var pageTok = graph.resolvePageAccessToken(token, pageId);
        if (pageTok.isPresent()) {
          formToken = pageTok.get();
        } else {
          pageTokenError = "Page access token unavailable — reconnect Meta";
        }
      }
      List<MetaGraphClient.NamedId> pixels =
          adAccountId == null ? List.of() : graph.listPixels(token, adAccountId);
      List<MetaGraphClient.NamedId> forms =
          pageId == null ? List.of() : graph.listLeadForms(formToken, pageId);
      List<Map<String, String>> ig = List.of();
      String igError = null;
      if (pageId != null) {
        try {
          ig =
              graph
                  .resolveInstagramForPage(token, pageId)
                  .map(n -> List.of(Map.of("id", n.id(), "name", n.name())))
                  .orElse(List.of());
        } catch (Exception e) {
          // Soft-fail — Pixel/Form selection must still work if IG lookup fails.
          igError = e.getMessage() == null ? "Instagram lookup failed" : e.getMessage();
          ig = List.of();
        }
        if (ig.isEmpty()) {
          java.util.Set<String> granted = java.util.Set.of();
          try {
            granted = graph.listGrantedScopes(metaProps.appId(), metaProps.appSecret(), token);
          } catch (Exception ignored) {
            // Unknown scopes — fall back to the Graph error (if any).
          }
          igError = MetaOAuthService.instagramLookupProblem(granted, igError);
        }
      }
      Map<String, Object> body = new HashMap<>();
      body.put("pixels", pixels);
      body.put("leadForms", forms);
      body.put("instagramAccounts", ig);
      body.put("instagramError", igError);
      body.put(
          "pixelError",
          pixels.isEmpty() ? "No Pixels on this ad account. Create one in Events Manager." : null);
      body.put(
          "leadFormError",
          pageId == null
              ? null
              : pageTokenError != null
                  ? pageTokenError
                  : forms.isEmpty()
                      ? "No Instant Forms on this Page."
                      : null);
      return body;
    }

    List<MetaGraphClient.NamedId> businesses = graph.listBusinesses(token);
    List<MetaGraphClient.NamedId> adAccounts =
        businessId != null && !businessId.isBlank()
            ? graph.listAdAccountsForBusiness(token, businessId)
            : graph.listAdAccounts(token);
    return Map.of(
        "businesses",
        businesses,
        "adAccounts",
        adAccounts,
        "pages",
        graph.listPages(token).stream().map(p -> Map.of("id", p.id(), "name", p.name())).toList());
  }

  @PostMapping("/api/v1/orgs/{orgId}/meta/oauth/complete")
  public Map<String, Object> complete(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) throws Exception {
    String userId = authz.requireAuthenticatedPermission(orgId, "ad_accounts.connect").userId();
    String nonce = str(body, "nonce");
    String businessId = blankToNull(str(body, "businessId"));
    String businessName = blankToNull(str(body, "businessName"));
    String adAccountId = blankToNull(str(body, "adAccountId"));
    String pageId = blankToNull(str(body, "pageId"));
    String igUserId = blankToNull(str(body, "igUserId"));
    String igUsername = blankToNull(str(body, "igUsername"));
    String pixelId = blankToNull(str(body, "pixelId"));
    String leadGenFormId = blankToNull(str(body, "leadGenFormId"));
    boolean replaceExisting = isTruthy(body.get("replaceExisting"));

    if (adAccountId == null || pageId == null) {
      throw new IllegalArgumentException("adAccountId and pageId are required");
    }

    var pending = connections.requireValidPending(nonce, orgId);
    if (!userId.equals(pending.userId()) && !"demo".equals(pending.tokenKind())) {
      // Completing user must be the initiator (or same org admin that started).
      // Allow org admins to finish if they started; reject cross-user nonce theft.
      throw new IllegalArgumentException("OAuth session belongs to a different user — restart Connect Meta");
    }
    String token = pending.accessToken();
    if (token == null || token.isBlank()) {
      throw new IllegalArgumentException("OAuth token not ready");
    }

    if (connections.hasConnection(orgId) && !replaceExisting) {
      // Broken ciphertext (rotated TOKEN_ENCRYPTION_KEY) must be replaceable without a checkbox fight.
      if (connections.toPublic(orgId).tokenUnreadable()) {
        replaceExisting = true;
      } else {
        throw new IllegalArgumentException(
            "Meta already connected. Pass replaceExisting=true to switch accounts.");
      }
    }

    String tokenKind = pending.tokenKind() == null ? "unknown" : pending.tokenKind();
    Instant expires = Instant.now().plusSeconds(60L * 60 * 24 * 55);

    if (!MetaDemoSupport.isDemoToken(token)) {
      if (!graph.ownsAdAccount(token, adAccountId)) {
        throw new IllegalArgumentException("Selected Ad Account is not authorized for this Meta user");
      }
      if (!graph.ownsPage(token, pageId)) {
        throw new IllegalArgumentException("Selected Page is not authorized for this Meta user");
      }
      if (!graph.ownsPixel(token, adAccountId, pixelId)) {
        throw new IllegalArgumentException("Selected Pixel is not on the authorized Ad Account");
      }
      String pageTok = graph.resolvePageAccessToken(token, pageId).orElse(token);
      if (!graph.ownsLeadForm(pageTok, pageId, leadGenFormId)) {
        throw new IllegalArgumentException("Selected Instant Form is not on the authorized Page");
      }
      if (igUserId != null) {
        try {
          var ig = graph.resolveInstagramForPage(token, pageId);
          if (ig.isEmpty() || !igUserId.equals(ig.get().id())) {
            throw new IllegalArgumentException(
                "Selected Instagram account is not linked to this Page");
          }
          igUsername = ig.get().name();
        } catch (IllegalArgumentException e) {
          throw e;
        } catch (Exception e) {
          throw new IllegalArgumentException(
              "Could not verify Instagram for this Page: "
                  + (e.getMessage() == null ? "Graph lookup failed" : e.getMessage()));
        }
      }
      try {
        var dbg = graph.debugToken(metaProps.appId(), metaProps.appSecret(), token);
        if (dbg.path("data").path("is_valid").asBoolean(true) == false) {
          throw new IllegalArgumentException("Meta token is not valid — reconnect");
        }
        long exp = dbg.path("data").path("expires_at").asLong(0);
        if (exp > 0) {
          expires = Instant.ofEpochSecond(exp);
        }
      } catch (IllegalArgumentException e) {
        throw e;
      } catch (Exception ignored) {
        // debug_token optional if app credentials temporarily unavailable in demo-adjacent setups
      }
    } else {
      tokenKind = "demo";
    }

    var facebookUser = graph.getFacebookUser(token);
    String metaUserId;
    String metaUserName;
    if (MetaDemoSupport.isDemoToken(token)) {
      metaUserId = facebookUser.map(MetaGraphClient.FacebookUser::id).orElse("demo_meta_user");
      metaUserName =
          facebookUser.map(MetaGraphClient.FacebookUser::name).orElse("Demo Meta User");
    } else {
      var fb =
          facebookUser.orElseThrow(
              () ->
                  new IllegalArgumentException(
                      "Could not resolve Facebook user id via Graph /me — reconnect Meta"));
      metaUserId = fb.id();
      metaUserName = fb.name();
      if (metaProps.appId() != null && metaProps.appId().equals(metaUserId)) {
        throw new IllegalArgumentException(
            "Invalid Facebook user identity (platform App ID is not a customer user id)");
      }
    }

    connections.markPendingConsumed(nonce, orgId);
    connections.upsert(
        new MetaConnectionStore.Connection(
            orgId,
            token,
            adAccountId,
            pageId,
            pixelId,
            leadGenFormId,
            expires,
            businessId,
            businessName,
            igUserId,
            igUsername,
            userId,
            tokenKind,
            null,
            businessName != null ? businessName : adAccountId,
            metaUserId,
            metaUserName));
    connections.clearPending(orgId);
    users.audit(
        orgId,
        userId,
        "meta.oauth.complete",
        "adAccount="
            + adAccountId
            + ";metaUser="
            + metaUserId
            + (metaUserName == null || metaUserName.isBlank() ? "" : ";metaName=" + metaUserName));

    Map<String, Object> leadgenSub;
    try {
      leadgenSub =
          leadgenSubscriptions.subscribeAfterPageSave(
              orgId, userId, token, pageId, MetaDemoSupport.isDemoToken(token));
    } catch (InsufficientMetaPermissionException e) {
      leadgenSub = leadgenSubscriptions.statusMap(orgId, e.getMessage());
    } catch (RuntimeException e) {
      leadgenSub = leadgenSubscriptions.statusMap(orgId, e.getMessage());
    }

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("item", connections.toPublic(orgId));
    out.put("leadgenSubscription", leadgenSub);
    out.put(
        "leadIntegrationReady",
        MetaLeadgenSubscriptionService.STATUS_SUBSCRIBED.equals(
            String.valueOf(leadgenSub.get("status"))));
    out.put(
        "billingNotice",
        "Your advertising campaigns run through your own Meta Ad Account. Meta bills your account directly. LeadOrbit does not collect your advertising spend.");
    return out;
  }

  @PatchMapping("/api/v1/orgs/{orgId}/meta/connection")
  public Map<String, Object> patchConnection(
      @PathVariable String orgId, @RequestBody Map<String, String> body) {
    String userId = authz.requireAuthenticatedPermission(orgId, "integrations.manage").userId();
    connections.updateLeadAssets(orgId, body.get("pixelId"), body.get("leadGenFormId"));
    users.audit(orgId, userId, "meta.connection.patch", "pixel/form update");
    return Map.of("item", connections.toPublic(orgId));
  }

  @PostMapping("/api/v1/orgs/{orgId}/meta/oauth/disconnect")
  public Map<String, Object> disconnect(@PathVariable String orgId) {
    var actor = authz.requireAuthenticatedPermission(orgId, "ad_accounts.disconnect");
    authz.enforceApproval(actor, "ad_accounts.disconnect", "ad_account", orgId, "disconnect");
    String userId = actor.userId();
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
    String userId = authz.requireAuthenticatedPermission(orgId, "ads.create").userId();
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
          body.get("plan") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
      Map<String, Object> result = launch.approve(orgId, new HashMap<>(plan));
      result.put("item", new java.util.LinkedHashMap<>(result));
      result.put(
          "billingNotice",
          "Campaign created on the customer's Meta Ad Account. Meta bills that account directly.");
      users.audit(
          orgId, userId, "meta.launch.approve", String.valueOf(result.get("metaCampaignId")));
      return ResponseEntity.ok(result);
    }
    throw new IllegalArgumentException("action must be prepare or approve");
  }

  @PostMapping("/api/v1/orgs/{orgId}/meta/campaigns/{metaCampaignId}/status")
  public Map<String, Object> setCampaignStatus(
      @PathVariable String orgId,
      @PathVariable String metaCampaignId,
      @RequestBody Map<String, Object> body)
      throws Exception {
    String status = String.valueOf(body.getOrDefault("status", "PAUSED"));
    boolean confirm =
        Boolean.TRUE.equals(body.get("confirmActivate"))
            || "true".equalsIgnoreCase(String.valueOf(body.get("confirmActivate")));
    String userId =
        "ACTIVE".equalsIgnoreCase(status.trim())
            ? authz.requireAuthenticatedPermission(orgId, "ads.publish").userId()
            : authz.requireAuthenticatedPermission(orgId, "ads.pause").userId();
    if ("ACTIVE".equalsIgnoreCase(status.trim())) {
      quotas.assertCanActivateCampaign(orgId);
    }
    Map<String, Object> result = launch.setCampaignStatus(orgId, metaCampaignId, status, confirm);
    resultsCache.invalidate(orgId, metaCampaignId);
    users.audit(orgId, userId, "meta.campaign.status", metaCampaignId + ":" + status);
    return result;
  }

  @GetMapping("/api/v1/orgs/{orgId}/meta/insights")
  public Map<String, Object> insights(
      @PathVariable String orgId, @RequestParam(required = false) String datePreset)
      throws Exception {
    authz.requirePermission(orgId, "ads.view_analytics");
    var scoped = connections.toPublic(orgId);
    if (scoped.adAccountId() != null && !scoped.adAccountId().isBlank()) {
      authz.requireAdAccountAccess(orgId, scoped.adAccountId());
    }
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
    String userId = authz.requireAuthenticatedPermission(orgId, "integrations.reauthorize").userId();
    var conn =
        connections
            .findSecrets(orgId)
            .orElseThrow(() -> new IllegalArgumentException("Meta not connected"));
    if (MetaDemoSupport.isDemoToken(conn.accessToken())) {
      Instant expires = Instant.now().plusSeconds(60L * 60 * 24 * 55);
      connections.upsert(
          new MetaConnectionStore.Connection(
              orgId,
              conn.accessToken(),
              conn.adAccountId(),
              conn.pageId(),
              conn.pixelId(),
              conn.leadGenFormId(),
              expires,
              conn.businessId(),
              conn.businessName(),
              conn.igUserId(),
              conn.igUsername(),
              conn.connectedByUserId(),
              "demo",
              conn.scopesJson(),
              conn.connectionLabel(),
              conn.metaUserId(),
              conn.metaUserName()));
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
    Instant expires =
        exchanged.expiresIn() == null
            ? conn.tokenExpiresAt()
            : Instant.now().plusSeconds(exchanged.expiresIn());
    connections.upsert(
        new MetaConnectionStore.Connection(
            orgId,
            exchanged.accessToken(),
            conn.adAccountId(),
            conn.pageId(),
            conn.pixelId(),
            conn.leadGenFormId(),
            expires,
            conn.businessId(),
            conn.businessName(),
            conn.igUserId(),
            conn.igUsername(),
            conn.connectedByUserId(),
            "long_lived",
            conn.scopesJson(),
            conn.connectionLabel(),
            conn.metaUserId(),
            conn.metaUserName()));
    users.audit(orgId, userId, "meta.token.refresh", "ok");
    return Map.of("ok", true, "tokenExpiresAt", expires == null ? null : expires.toString());
  }

  private String resolveToken(String orgId, String nonce) {
    if (nonce != null && !nonce.isBlank()) {
      var pending = connections.requireValidPending(nonce, orgId);
      if (!pending.hasToken()) {
        throw new IllegalArgumentException("OAuth token not ready");
      }
      return pending.accessToken();
    }
    return connections
        .findSecrets(orgId)
        .map(MetaConnectionStore.Connection::accessToken)
        .orElseThrow(
            () -> new IllegalArgumentException("OAuth token not ready — reconnect Connect Meta"));
  }

  private static RedirectView redirectError(String base, String message) {
    return new RedirectView(
        base
            + "?error="
            + java.net.URLEncoder.encode(
                message == null ? "oauth_error" : message,
                java.nio.charset.StandardCharsets.UTF_8));
  }

  private static String blankToNull(String v) {
    if (v == null) {
      return null;
    }
    String t = v.trim();
    return t.isEmpty() ? null : t;
  }

  private static String str(Map<String, Object> body, String key) {
    Object v = body.get(key);
    return v == null ? null : String.valueOf(v);
  }

  private static boolean isTruthy(Object v) {
    if (v == null) {
      return false;
    }
    if (v instanceof Boolean b) {
      return b;
    }
    String s = String.valueOf(v).trim();
    return "true".equalsIgnoreCase(s) || "1".equals(s) || "yes".equalsIgnoreCase(s);
  }
}
