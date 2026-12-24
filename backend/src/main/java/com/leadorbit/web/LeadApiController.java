package com.leadorbit.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.billing.QuotaService;
import com.leadorbit.security.AccessContext;
import com.leadorbit.security.AuthorizationService;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.RbacStore;
import com.leadorbit.store.NotificationStore;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LeadApiController {

  private final LeadStore leads;
  private final ObjectMapper mapper;
  private final OrgAccessService access;
  private final AuthorizationService authz;
  private final QuotaService quotas;
  private final NotificationStore notifications;
  private final RbacStore rbac;

  public LeadApiController(
      LeadStore leads,
      ObjectMapper mapper,
      OrgAccessService access,
      AuthorizationService authz,
      QuotaService quotas,
      NotificationStore notifications,
      RbacStore rbac) {
    this.leads = leads;
    this.mapper = mapper;
    this.access = access;
    this.authz = authz;
    this.quotas = quotas;
    this.notifications = notifications;
    this.rbac = rbac;
  }

  @GetMapping("/api/v1/orgs/{orgId}/leads")
  public Map<String, Object> list(@PathVariable String orgId) {
    AccessContext ctx = authz.requirePermission(orgId, "leads.view");
    return Map.of(
        "items",
        authz.visibleLeads(orgId).stream().map(lead -> authz.presentLead(ctx, lead)).toList());
  }

  @GetMapping("/api/v1/orgs/{orgId}/leads.csv")
  public ResponseEntity<byte[]> exportCsv(@PathVariable String orgId) {
    AccessContext ctx = authz.requirePermission(orgId, "leads.export");
    authz.enforceApproval(ctx, "leads.export", "lead", orgId, "csv");
    StringBuilder csv = new StringBuilder("full_name,email,phone,source,stage,created_at\n");
    for (LeadStore.Lead lead : authz.visibleLeads(orgId)) {
      var presented = authz.presentLead(ctx, lead);
      csv.append(csvCell(String.valueOf(presented.get("fullName"))))
          .append(',')
          .append(csvCell(presented.get("email") == null ? "" : String.valueOf(presented.get("email"))))
          .append(',')
          .append(csvCell(presented.get("phone") == null ? "" : String.valueOf(presented.get("phone"))))
          .append(',')
          .append(csvCell(lead.source()))
          .append(',')
          .append(csvCell(lead.stage()))
          .append(',')
          .append(csvCell(lead.createdAt()))
          .append('\n');
    }
    byte[] body = csv.toString().getBytes(StandardCharsets.UTF_8);
    rbac.audit(orgId, ctx.userId(), "leads.export", "lead", orgId, "csv");
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"leads-" + orgId + ".csv\"")
        .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
        .body(body);
  }

  private static String csvCell(String value) {
    String v = value == null ? "" : value;
    if (v.contains(",") || v.contains("\"") || v.contains("\n")) {
      return "\"" + v.replace("\"", "\"\"") + "\"";
    }
    return v;
  }

  @GetMapping("/api/v1/public/pages/{orgId}/{slug}")
  public Map<String, Object> publicLanding(
      @PathVariable String orgId, @PathVariable String slug) {
    var page =
        leads
            .findLandingPage(orgId, slug)
            .orElseThrow(
                () ->
                    new org.springframework.web.server.ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Landing page not found"));
    return Map.of(
        "item",
        Map.of(
            "id", page.id(),
            "orgId", page.orgId(),
            "campaignId", page.campaignId() == null ? "" : page.campaignId(),
            "slug", page.slug(),
            "title", page.title(),
            "headline", page.headline() == null ? "" : page.headline(),
            "bodyText", page.bodyText() == null ? "" : page.bodyText(),
            "status", page.status(),
            // Business WhatsApp (digits with country code) for the thank-you "Chat on WhatsApp" button.
            "whatsappNumber", leads.findLandingWhatsApp(orgId, page.id()).orElse("")));
  }

  @PostMapping("/api/v1/public/forms/{orgId}/submit")
  public ResponseEntity<Map<String, Object>> submit(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) throws Exception {
    quotas.assertCanAddLead(orgId);
    String fullName = str(body.get("fullName"));
    String email = str(body.get("email"));
    String phone = str(body.get("phone"));
    // Property buyers share a phone far more readily than an email; sales calls need the phone.
    if (fullName == null) {
      throw new IllegalArgumentException("Please enter your name");
    }
    String phoneDigits = phone == null ? "" : phone.replaceAll("[^0-9]", "");
    if (phoneDigits.length() < 10 || phoneDigits.length() > 15) {
      throw new IllegalArgumentException("Please enter a valid mobile number");
    }
    if (email != null && !email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
      throw new IllegalArgumentException("Please enter a valid email, or leave it blank");
    }
    String campaignId = str(body.get("campaignId"));
    String pageId = str(body.get("pageId"));
    var lead =
        leads.createLead(
            orgId, campaignId, pageId, fullName, email, phone, mapper.writeValueAsString(body));
    try {
      notifications.notifyOrg(
          orgId,
          "lead",
          "New website lead",
          (fullName == null ? "Lead" : fullName) + " submitted a landing form");
    } catch (Exception ignored) {
      // Never fail lead capture on notification errors
    }
    return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("item", lead));
  }

  private static String str(Object value) {
    if (value == null) {
      return null;
    }
    String s = String.valueOf(value).trim();
    return s.isBlank() ? null : s;
  }
}
