package com.leadorbit.web;

import com.leadorbit.ai.AiConfigResolver;
import com.leadorbit.ai.OpenAiClient;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.security.OrgAccessService.OrgAccess;
import com.leadorbit.store.AiCredentialStore;
import com.leadorbit.store.AiCredentialStore.PublicCredential;
import com.leadorbit.store.AiUsageStore;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/orgs/{orgId}/ai")
public class AiProviderApiController {

  private static final Set<String> PROVIDERS =
      Set.of("openai", "openrouter", "anthropic", "google");

  private final OrgAccessService access;
  private final AiCredentialStore credentials;
  private final AiConfigResolver resolver;
  private final OpenAiClient openAiClient;
  private final AiUsageStore usageStore;

  public AiProviderApiController(
      OrgAccessService access,
      AiCredentialStore credentials,
      AiConfigResolver resolver,
      OpenAiClient openAiClient,
      AiUsageStore usageStore) {
    this.access = access;
    this.credentials = credentials;
    this.resolver = resolver;
    this.openAiClient = openAiClient;
    this.usageStore = usageStore;
  }

  @GetMapping("/status")
  public Map<String, Object> status(@PathVariable String orgId, HttpServletRequest request) {
    OrgAccess oa = requireMember(orgId, request);
    boolean configured = resolver.hasAnyConfiguration(oa.orgId(), oa.userId());
    return Map.of(
        "configured",
        configured,
        "code",
        configured ? "AI_READY" : "AI_CONFIGURATION_REQUIRED",
        "managedAiEnabled",
        resolver.managedAiEnabled(),
        "platformKeyPresentButDisabled",
        openAiClient.configured() && !resolver.managedAiEnabled(),
        "providers",
        List.of("openai", "openrouter", "anthropic", "google"));
  }

  @GetMapping("/usage")
  public Map<String, Object> usage(@PathVariable String orgId, HttpServletRequest request) {
    OrgAccess oa = requireMember(orgId, request);
    return usageStore.orgReport(oa.orgId());
  }

  @PutMapping("/usage/limits")
  public Map<String, Object> updateLimits(
      @PathVariable String orgId, @RequestBody Map<String, Object> body, HttpServletRequest request) {
    OrgAccess oa = requireMember(orgId, request);
    if (!oa.role().canManageBilling()) {
      throw new ResponseStatusException(
          HttpStatus.FORBIDDEN, "Only owners/admins can update AI usage limits");
    }
    int req = body.get("monthlyRequestLimit") instanceof Number n ? n.intValue() : 500;
    int img = body.get("monthlyImageLimit") instanceof Number n ? n.intValue() : 50;
    Double budget =
        body.get("monthlyBudgetUsd") instanceof Number n ? n.doubleValue() : null;
    int alert = body.get("alertAtPercent") instanceof Number n ? n.intValue() : 80;
    usageStore.updateLimits(oa.orgId(), req, img, budget, alert);
    return usageStore.orgReport(oa.orgId());
  }

  @GetMapping("/credentials")
  public List<PublicCredential> list(@PathVariable String orgId, HttpServletRequest request) {
    OrgAccess oa = requireMember(orgId, request);
    return credentials.listForOrg(oa.orgId(), oa.userId());
  }

  @PostMapping("/credentials")
  public PublicCredential create(
      @PathVariable String orgId,
      @RequestBody Map<String, Object> body,
      HttpServletRequest request) {
    OrgAccess oa = requireMember(orgId, request);
    String scope = str(body, "scope", "organization");
    if (!"organization".equals(scope) && !"personal".equals(scope)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "scope must be organization or personal");
    }
    if ("organization".equals(scope) && !oa.role().canManageBilling()) {
      throw new ResponseStatusException(
          HttpStatus.FORBIDDEN, "Only owners/admins can add organization AI credentials");
    }
    String provider = str(body, "provider", "").toLowerCase();
    if (!PROVIDERS.contains(provider)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported provider");
    }
    String apiKey = str(body, "apiKey", "");
    if (apiKey.isBlank()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "apiKey is required");
    }
    return credentials.create(
        oa.orgId(),
        oa.userId(),
        scope,
        provider,
        str(body, "label", provider),
        apiKey,
        str(body, "baseUrl", null),
        str(body, "defaultModel", null));
  }

  @PostMapping("/credentials/{id}/test")
  public Map<String, Object> test(
      @PathVariable String orgId, @PathVariable String id, HttpServletRequest request) {
    OrgAccess oa = requireMember(orgId, request);
    var cred =
        credentials
            .find(oa.orgId(), id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Credential not found"));
    if ("personal".equals(cred.scope()) && !oa.userId().equals(cred.userId())) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cannot test another user's personal key");
    }
    String key =
        credentials
            .decryptKey(oa.orgId(), id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    boolean ok = false;
    String detail = "";
    try {
      ok = probeProvider(cred.provider(), key, cred.baseUrl());
      detail = ok ? "Connection successful" : "Provider rejected the credential";
    } catch (Exception e) {
      detail = e.getMessage() == null ? "Test failed" : e.getMessage();
      ok = false;
    }
    credentials.markTest(oa.orgId(), id, ok);
    return Map.of("ok", ok, "detail", detail);
  }

  @DeleteMapping("/credentials/{id}")
  public ResponseEntity<Void> delete(
      @PathVariable String orgId, @PathVariable String id, HttpServletRequest request) {
    OrgAccess oa = requireMember(orgId, request);
    var cred =
        credentials
            .find(oa.orgId(), id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Credential not found"));
    if ("organization".equals(cred.scope()) && !oa.role().canManageBilling()) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only owners/admins can delete org credentials");
    }
    if ("personal".equals(cred.scope()) && !oa.userId().equals(cred.userId())) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cannot delete another user's personal key");
    }
    credentials.delete(oa.orgId(), id);
    return ResponseEntity.noContent().build();
  }

  @GetMapping("/models")
  public List<Map<String, Object>> models(@PathVariable String orgId, HttpServletRequest request) {
    requireMember(orgId, request);
    return credentials.listCapabilities();
  }

  private boolean probeProvider(String provider, String key, String baseUrl) throws Exception {
    HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(12)).build();
    String url;
    switch (provider) {
      case "openrouter" -> url = "https://openrouter.ai/api/v1/models";
      case "anthropic" -> url = "https://api.anthropic.com/v1/models";
      case "google" -> url =
          "https://generativelanguage.googleapis.com/v1beta/models?key=" + key;
      default -> url = (baseUrl != null && !baseUrl.isBlank() ? baseUrl.replaceAll("/$", "") : "https://api.openai.com")
          + "/v1/models";
    }
    HttpRequest.Builder b =
        HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).GET();
    if ("anthropic".equals(provider)) {
      b.header("x-api-key", key).header("anthropic-version", "2023-06-01");
    } else if (!"google".equals(provider)) {
      b.header("Authorization", "Bearer " + key);
    }
    if ("openrouter".equals(provider)) {
      b.header("HTTP-Referer", "https://leadorbit.app");
      b.header("X-Title", "LeadOrbit");
    }
    HttpResponse<String> resp = client.send(b.build(), HttpResponse.BodyHandlers.ofString());
    return resp.statusCode() >= 200 && resp.statusCode() < 300;
  }

  private OrgAccess requireMember(String orgId, HttpServletRequest request) {
    return access.requireOrgAccess(orgId);
  }

  private static String str(Map<String, Object> body, String key, String fallback) {
    Object v = body.get(key);
    if (v == null) return fallback;
    String s = String.valueOf(v).trim();
    return s.isEmpty() ? fallback : s;
  }
}
