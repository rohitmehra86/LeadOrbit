package com.leadorbit.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.config.AppProperties;
import com.leadorbit.config.MetaProperties;
import com.leadorbit.meta.MetaSignedRequest;
import com.leadorbit.store.MetaConnectionStore;
import com.leadorbit.store.UserStore;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Meta Facebook Login compliance callbacks (deauthorize + data deletion).
 *
 * <p>Configure these exact URLs in Meta Developer Dashboard → App settings / Facebook Login:
 *
 * <ul>
 *   <li>Deauthorize: {@code POST /api/v1/meta/facebook/deauthorize}
 *   <li>Data deletion: {@code POST /api/v1/meta/facebook/data-deletion}
 * </ul>
 *
 * Does not change the OAuth callback at {@code /api/v1/meta/oauth/callback}.
 */
@RestController
public class MetaComplianceController {

  private final MetaProperties meta;
  private final AppProperties app;
  private final MetaConnectionStore connections;
  private final UserStore users;
  private final ObjectMapper mapper;

  public MetaComplianceController(
      MetaProperties meta,
      AppProperties app,
      MetaConnectionStore connections,
      UserStore users,
      ObjectMapper mapper) {
    this.meta = meta;
    this.app = app;
    this.connections = connections;
    this.users = users;
    this.mapper = mapper;
  }

  @PostMapping(
      value = "/api/v1/meta/facebook/deauthorize",
      consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
  public ResponseEntity<Map<String, Object>> deauthorize(
      @RequestParam("signed_request") String signedRequest) {
    var parsed = MetaSignedRequest.parse(signedRequest, meta.appSecret(), mapper);
    if (parsed.isEmpty()) {
      return ResponseEntity.badRequest()
          .body(Map.of("ok", false, "error", "invalid_signed_request"));
    }
    String metaUserId = parsed.get().userId();
    int removed = connections.disconnectByMetaUserId(metaUserId);
    // Tenant-scoped audit per affected org is already cleared; log a platform audit row per org count.
    users.audit(
        null,
        null,
        "meta.facebook.deauthorize",
        "metaUser=" + metaUserId + ";orgsRemoved=" + removed);
    return ResponseEntity.ok(
        Map.of(
            "ok",
            true,
            "metaUserId",
            metaUserId,
            "connectionsRemoved",
            removed));
  }

  @PostMapping(
      value = "/api/v1/meta/facebook/data-deletion",
      consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
  public ResponseEntity<Map<String, Object>> dataDeletion(
      @RequestParam("signed_request") String signedRequest) {
    var parsed = MetaSignedRequest.parse(signedRequest, meta.appSecret(), mapper);
    if (parsed.isEmpty()) {
      return ResponseEntity.badRequest()
          .body(Map.of("ok", false, "error", "invalid_signed_request"));
    }
    String metaUserId = parsed.get().userId();
    int removed = connections.disconnectByMetaUserId(metaUserId);
    var req =
        connections.createOrGetDeletionRequest(
            metaUserId,
            removed,
            "Disconnected Meta tokens/assets for Facebook user; LeadOrbit account login data retained unless separately requested.");
    users.audit(
        null,
        null,
        "meta.facebook.data_deletion",
        "metaUser="
            + metaUserId
            + ";code="
            + req.confirmationCode()
            + ";orgsRemoved="
            + removed);

    String statusUrl =
        trimSlash(app.appUrl())
            + "/api/v1/meta/facebook/data-deletion/status/"
            + req.confirmationCode();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("url", statusUrl);
    body.put("confirmation_code", req.confirmationCode());
    return ResponseEntity.ok(body);
  }

  @GetMapping(
      value = "/api/v1/meta/facebook/data-deletion/status/{code}",
      produces = {MediaType.TEXT_HTML_VALUE, MediaType.APPLICATION_JSON_VALUE})
  public ResponseEntity<?> deletionStatus(@PathVariable String code) {
    var req = connections.findDeletionByCode(code);
    if (req.isEmpty()) {
      return ResponseEntity.notFound().build();
    }
    var r = req.get();
    Map<String, Object> json = new LinkedHashMap<>();
    json.put("confirmation_code", r.confirmationCode());
    json.put("status", r.status());
    json.put("orgs_affected", r.orgsAffected());
    json.put("detail", r.detail());
    json.put("completed_at", r.completedAt() == null ? null : r.completedAt().toString());
    // HTML for Meta users clicking the status link.
    String html =
        """
        <!DOCTYPE html><html lang="en"><head><meta charset="utf-8"/>
        <title>LeadOrbit data deletion status</title>
        <style>body{font-family:system-ui,sans-serif;max-width:640px;margin:2rem auto;padding:0 1rem;line-height:1.5}</style>
        </head><body>
        <h1>Data deletion status</h1>
        <p>Confirmation code: <strong>%s</strong></p>
        <p>Status: <strong>%s</strong></p>
        <p>Meta connections removed for your Facebook user across %d organization(s).</p>
        <p>%s</p>
        </body></html>
        """
            .formatted(
                escape(r.confirmationCode()),
                escape(r.status()),
                r.orgsAffected(),
                escape(r.detail() == null ? "" : r.detail()));
    return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(html);
  }

  private static String trimSlash(String url) {
    if (url == null || url.isBlank()) {
      return "https://leadorbit-tsaf.onrender.com";
    }
    return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
  }

  private static String escape(String s) {
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }
}
