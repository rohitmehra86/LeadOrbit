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

  /**
   * Browser/Meta UI probe for the deauthorize callback URL. Meta servers still POST
   * {@code signed_request} to {@link #deauthorize(String)}.
   */
  @GetMapping(
      value = "/api/v1/meta/facebook/deauthorize",
      produces = MediaType.TEXT_HTML_VALUE)
  public ResponseEntity<String> deauthorizeInstructions() {
    String html =
        """
        <!DOCTYPE html><html lang="en"><head><meta charset="utf-8"/>
        <meta name="viewport" content="width=device-width, initial-scale=1"/>
        <title>LeadOrbit — Meta deauthorize callback</title>
        <style>
          body{font-family:system-ui,sans-serif;max-width:720px;margin:2rem auto;padding:0 1rem;line-height:1.55;color:#0f172a}
          code{color:#0e7490}
        </style>
        </head><body>
        <h1>Meta deauthorize callback</h1>
        <p>This URL is LeadOrbit’s <strong>Facebook Login deauthorize callback</strong>.</p>
        <p>When a person removes LeadOrbit from Facebook → Apps and websites, Meta
        <strong>POSTs</strong> a <code>signed_request</code> here. We disconnect Meta tokens
        for that Facebook user across LeadOrbit organizations.</p>
        <p>Opening this page in a browser (GET) only shows these instructions — that is expected.</p>
        <p>Callback: <code>%s/api/v1/meta/facebook/deauthorize</code></p>
        <p><a href="%s/data-deletion">Data deletion instructions</a> ·
           <a href="%s/privacy">Privacy Policy</a></p>
        </body></html>
        """
            .formatted(trimSlash(app.appUrl()), trimSlash(app.appUrl()), trimSlash(app.appUrl()));
    return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(html);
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

  /**
   * Human-readable instructions for Meta App settings → Basic → "Data deletion instructions URL".
   * Meta's automated callback remains {@link #dataDeletion(String)} (POST with signed_request).
   */
  @GetMapping(
      value = "/api/v1/meta/facebook/data-deletion",
      produces = MediaType.TEXT_HTML_VALUE)
  public ResponseEntity<String> dataDeletionInstructions() {
    String html =
        """
        <!DOCTYPE html><html lang="en"><head><meta charset="utf-8"/>
        <meta name="viewport" content="width=device-width, initial-scale=1"/>
        <title>LeadOrbit — Meta data deletion</title>
        <style>
          body{font-family:system-ui,sans-serif;max-width:720px;margin:2rem auto;padding:0 1rem;line-height:1.55;color:#0f172a}
          h1{font-size:1.75rem;margin-bottom:.5rem} h2{font-size:1.15rem;margin-top:1.75rem}
          code,a{color:#0e7490} .box{border:1px solid #cbd5e1;border-radius:12px;padding:1rem 1.25rem;background:#f8fafc;margin-top:1rem}
        </style>
        </head><body>
        <h1>Meta / Facebook data deletion</h1>
        <p>LeadOrbit stores Meta connection tokens and asset IDs only after you connect Meta inside the product.</p>
        <div class="box">
          <p><strong>How to delete Meta-linked data</strong></p>
          <ol>
            <li>Sign in to LeadOrbit → <em>Integrations → Meta</em>.</li>
            <li>Click <strong>Disconnect</strong> (or Disconnect &amp; reconnect).</li>
            <li>That removes encrypted Meta tokens and linked Ad Account / Page / Pixel IDs for your organization.</li>
          </ol>
          <p>You can also remove LeadOrbit from Facebook → Settings → Apps and websites. Facebook then calls our
          automated deletion callback; we disconnect Meta data for that Facebook user and return a confirmation status URL.</p>
        </div>
        <h2>Automated callback (for Meta)</h2>
        <p>Meta servers POST <code>signed_request</code> to this same path. Browsers use GET (this page). Status links look like:</p>
        <p><code>%s/api/v1/meta/facebook/data-deletion/status/{confirmation_code}</code></p>
        <h2>Contact</h2>
        <p>Privacy: <a href="mailto:mehr.rohit86@gmail.com">mehr.rohit86@gmail.com</a> ·
           <a href="%s/privacy">Privacy Policy</a> · <a href="%s/data-deletion">Instructions (site)</a></p>
        </body></html>
        """
            .formatted(trimSlash(app.appUrl()), trimSlash(app.appUrl()), trimSlash(app.appUrl()));
    return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(html);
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
