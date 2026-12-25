package com.leadorbit.store;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class LeadStore {

  public record Lead(
      String id,
      String orgId,
      String campaignId,
      String pageId,
      String fullName,
      String email,
      String phone,
      String source,
      String stage,
      String assignedUserId,
      String propertyId,
      String notes,
      String nextFollowUp,
      String createdAt) {}

  public record LandingPage(
      String id,
      String orgId,
      String campaignId,
      String slug,
      String title,
      String headline,
      String bodyText,
      String status) {}

  private final JdbcTemplate jdbc;

  public LeadStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public LandingPage upsertLandingPage(
      String orgId,
      String campaignId,
      String slug,
      String title,
      String headline,
      String bodyText) {
    Optional<LandingPage> existing = findLandingPageAny(orgId, slug);
    if (existing.isPresent()) {
      jdbc.update(
          """
          UPDATE lo_landing_pages
          SET campaign_id = ?, title = ?, headline = ?, body_text = ?, status = 'published'
          WHERE org_id = ? AND slug = ?
          """,
          campaignId,
          title,
          headline,
          bodyText,
          orgId,
          slug);
      return findLandingPage(orgId, slug).orElseThrow();
    }
    String id = UUID.randomUUID().toString();
    jdbc.update(
        """
        INSERT INTO lo_landing_pages
          (id, org_id, campaign_id, slug, title, headline, body_text, status)
        VALUES (?, ?, ?, ?, ?, ?, ?, 'published')
        """,
        id,
        orgId,
        campaignId,
        slug,
        title,
        headline,
        bodyText);
    return findLandingPage(orgId, slug).orElseThrow();
  }

  private Optional<LandingPage> findLandingPageAny(String orgId, String slug) {
    return jdbc
        .query(
            """
            SELECT id, org_id, campaign_id, slug, title, headline, body_text, status
            FROM lo_landing_pages WHERE org_id = ? AND slug = ?
            """,
            (rs, i) -> mapPage(rs),
            orgId,
            slug)
        .stream()
        .findFirst();
  }

  public Optional<LandingPage> findLandingPage(String orgId, String slug) {
    return jdbc
        .query(
            """
            SELECT id, org_id, campaign_id, slug, title, headline, body_text, status
            FROM lo_landing_pages WHERE org_id = ? AND slug = ? AND status = 'published'
            """,
            (rs, i) -> mapPage(rs),
            orgId,
            slug)
        .stream()
        .findFirst();
  }

  /**
   * WhatsApp number (digits with country code) for the lead page's "Chat on WhatsApp" button. A
   * blank or invalid number clears it. Never fails the launch: a database that doesn't have the
   * whatsapp_number column yet (Supabase before the migration) just skips the button.
   */
  public void setLandingWhatsApp(String orgId, String slug, String rawNumber) {
    try {
      jdbc.update(
          "UPDATE lo_landing_pages SET whatsapp_number = ? WHERE org_id = ? AND slug = ?",
          normalizeWhatsApp(rawNumber),
          orgId,
          slug);
    } catch (org.springframework.dao.DataAccessException e) {
      // Column missing: the page works without the button.
    }
  }

  /** The lead page's WhatsApp number, or empty (none set, or the column doesn't exist yet). */
  public Optional<String> findLandingWhatsApp(String orgId, String pageId) {
    try {
      return jdbc
          .query(
              "SELECT whatsapp_number FROM lo_landing_pages WHERE org_id = ? AND id = ?",
              (rs, i) -> rs.getString(1),
              orgId,
              pageId)
          .stream()
          .filter(n -> n != null && !n.isBlank())
          .findFirst();
    } catch (org.springframework.dao.DataAccessException e) {
      return Optional.empty();
    }
  }

  /**
   * wa.me format: digits only, with country code. A 10-digit Indian mobile (optionally with a
   * leading 0) gets 91. Returns null unless the result is 10-15 digits.
   */
  public static String normalizeWhatsApp(String raw) {
    if (raw == null) {
      return null;
    }
    String d = raw.replaceAll("[^0-9]", "");
    if (raw.strip().startsWith("00")) {
      d = d.substring(2);
    }
    if (d.length() == 11 && d.startsWith("0")) {
      d = d.substring(1);
    }
    if (d.length() == 10 && !raw.strip().startsWith("+")) {
      d = "91" + d;
    }
    return d.length() >= 10 && d.length() <= 15 ? d : null;
  }

  private static LandingPage mapPage(java.sql.ResultSet rs) throws java.sql.SQLException {
    return new LandingPage(
        rs.getString("id"),
        rs.getString("org_id"),
        rs.getString("campaign_id"),
        rs.getString("slug"),
        rs.getString("title"),
        rs.getString("headline"),
        rs.getString("body_text"),
        rs.getString("status"));
  }

  public Lead createLead(
      String orgId,
      String campaignId,
      String pageId,
      String fullName,
      String email,
      String phone,
      String payloadJson) {
    return createLead(
        orgId, campaignId, pageId, fullName, email, phone, "landing_page", payloadJson);
  }

  public Lead createLead(
      String orgId,
      String campaignId,
      String pageId,
      String fullName,
      String email,
      String phone,
      String source,
      String payloadJson) {
    return createLead(orgId, campaignId, pageId, fullName, email, phone, source, payloadJson, null);
  }

  public Lead createLead(
      String orgId,
      String campaignId,
      String pageId,
      String fullName,
      String email,
      String phone,
      String source,
      String payloadJson,
      String metaLeadgenId) {
    if (metaLeadgenId != null && !metaLeadgenId.isBlank()) {
      Optional<Lead> byMeta = findByMetaLeadgenId(orgId, metaLeadgenId.trim());
      if (byMeta.isPresent()) {
        return byMeta.get();
      }
    }
    Optional<Lead> existing = findDuplicate(orgId, email, phone);
    if (existing.isPresent()) {
      Lead e = existing.get();
      // Merge source attribution into notes — do not create a second tenant row.
      String note =
          (e.notes() == null ? "" : e.notes() + "\n")
              + "Duplicate ingest from "
              + (source == null ? "unknown" : source)
              + " at "
              + java.time.Instant.now();
      updateCrm(orgId, e.id(), e.stage(), e.assignedUserId(), e.propertyId(), note, e.nextFollowUp());
      if (metaLeadgenId != null && !metaLeadgenId.isBlank()) {
        try {
          jdbc.update(
              """
              UPDATE lo_leads SET meta_leadgen_id = COALESCE(meta_leadgen_id, ?)
              WHERE id = ? AND org_id = ?
              """,
              metaLeadgenId.trim(),
              e.id(),
              orgId);
        } catch (Exception ignored) {
        }
      }
      return findLead(orgId, e.id()).orElse(e);
    }
    String id = UUID.randomUUID().toString();
    try {
      jdbc.update(
          """
          INSERT INTO lo_leads
            (id, org_id, campaign_id, page_id, full_name, email, phone, source, payload, meta_leadgen_id)
          VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          """,
          id,
          orgId,
          campaignId,
          pageId,
          fullName,
          email,
          phone,
          source == null || source.isBlank() ? "landing_page" : source,
          payloadJson == null ? "{}" : payloadJson,
          metaLeadgenId == null || metaLeadgenId.isBlank() ? null : metaLeadgenId.trim());
    } catch (Exception e) {
      // Unique (org, meta_leadgen_id) race — return the winner
      if (metaLeadgenId != null && !metaLeadgenId.isBlank()) {
        Optional<Lead> raced = findByMetaLeadgenId(orgId, metaLeadgenId.trim());
        if (raced.isPresent()) {
          return raced.get();
        }
      }
      throw e;
    }
    return listLeads(orgId).stream().filter(l -> l.id().equals(id)).findFirst().orElseThrow();
  }

  public Optional<Lead> findByMetaLeadgenId(String orgId, String metaLeadgenId) {
    if (metaLeadgenId == null || metaLeadgenId.isBlank()) {
      return Optional.empty();
    }
    try {
      return jdbc
          .query(
              """
              SELECT id, org_id, campaign_id, page_id, full_name, email, phone, source,
                     COALESCE(stage, 'new') AS stage, assigned_user_id, property_id, notes,
                     CAST(next_follow_up AS VARCHAR) AS next_follow_up,
                     CAST(created_at AS VARCHAR) AS created_at
              FROM lo_leads
              WHERE org_id = ? AND meta_leadgen_id = ?
              LIMIT 1
              """,
              (rs, i) -> mapLead(rs),
              orgId,
              metaLeadgenId.trim())
          .stream()
          .findFirst();
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  /** Same-org email or phone match within recent history — used for Instant Form / form dedup. */
  public Optional<Lead> findDuplicate(String orgId, String email, String phone) {
    String em = email == null ? "" : email.trim().toLowerCase();
    String ph = phone == null ? "" : phone.trim();
    if (em.isBlank() && ph.isBlank()) {
      return Optional.empty();
    }
    try {
      return jdbc
          .query(
              """
              SELECT id, org_id, campaign_id, page_id, full_name, email, phone, source,
                     COALESCE(stage, 'new') AS stage, assigned_user_id, property_id, notes,
                     CAST(next_follow_up AS VARCHAR) AS next_follow_up,
                     CAST(created_at AS VARCHAR) AS created_at
              FROM lo_leads
              WHERE org_id = ?
                AND (
                  (? <> '' AND lower(coalesce(email,'')) = ?)
                  OR (? <> '' AND coalesce(phone,'') = ?)
                )
              ORDER BY created_at DESC
              LIMIT 1
              """,
              (rs, i) -> mapLead(rs),
              orgId,
              em,
              em,
              ph,
              ph)
          .stream()
          .findFirst();
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  public List<Lead> listLeads(String orgId) {
    return jdbc.query(
        """
        SELECT id, org_id, campaign_id, page_id, full_name, email, phone, source,
               COALESCE(stage, 'new') AS stage, assigned_user_id, property_id, notes,
               CAST(next_follow_up AS VARCHAR) AS next_follow_up,
               CAST(created_at AS VARCHAR) AS created_at
        FROM lo_leads WHERE org_id = ? ORDER BY created_at DESC
        """,
        (rs, i) -> mapLead(rs),
        orgId);
  }

  public Optional<String> createdBy(String orgId, String leadId) {
    try {
      return jdbc
          .query(
              "SELECT created_by_user_id FROM lo_leads WHERE org_id = ? AND id = ?",
              (rs, i) -> rs.getString(1),
              orgId,
              leadId)
          .stream()
          .filter(v -> v != null && !v.isBlank())
          .findFirst();
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  public Optional<Lead> findLead(String orgId, String leadId) {
    return jdbc
        .query(
            """
            SELECT id, org_id, campaign_id, page_id, full_name, email, phone, source,
                   COALESCE(stage, 'new') AS stage, assigned_user_id, property_id, notes,
                   CAST(next_follow_up AS VARCHAR) AS next_follow_up,
                   CAST(created_at AS VARCHAR) AS created_at
            FROM lo_leads WHERE org_id = ? AND id = ?
            """,
            (rs, i) -> mapLead(rs),
            orgId,
            leadId)
        .stream()
        .findFirst();
  }

  private static Lead mapLead(java.sql.ResultSet rs) throws java.sql.SQLException {
    return new Lead(
        rs.getString("id"),
        rs.getString("org_id"),
        rs.getString("campaign_id"),
        rs.getString("page_id"),
        rs.getString("full_name"),
        rs.getString("email"),
        rs.getString("phone"),
        rs.getString("source"),
        rs.getString("stage"),
        rs.getString("assigned_user_id"),
        rs.getString("property_id"),
        rs.getString("notes"),
        rs.getString("next_follow_up"),
        rs.getString("created_at"));
  }

  public Lead updateCrm(
      String orgId,
      String leadId,
      String stage,
      String assignedUserId,
      String propertyId,
      String notes,
      String nextFollowUp) {
    // Null request field = leave unchanged (stage-only drag/drop). Blank string = clear.
    // Resolve in Java so next_follow_up (timestamptz) is never assigned a TRIM()'d text expression.
    Lead existing = findLead(orgId, leadId).orElseThrow();
    String newStage = stage != null ? stage : existing.stage();
    String newAssigned =
        assignedUserId == null ? existing.assignedUserId() : emptyToNull(assignedUserId);
    String newProperty = propertyId == null ? existing.propertyId() : emptyToNull(propertyId);
    String newNotes = notes == null ? existing.notes() : notes;
    String newFollowUp =
        nextFollowUp == null ? existing.nextFollowUp() : emptyToNull(nextFollowUp);

    jdbc.update(
        """
        UPDATE lo_leads
        SET stage = ?,
            assigned_user_id = ?,
            property_id = ?,
            notes = ?,
            next_follow_up = CAST(? AS TIMESTAMP WITH TIME ZONE)
        WHERE org_id = ? AND id = ?
        """,
        newStage,
        newAssigned,
        newProperty,
        newNotes,
        normalizeFollowUp(newFollowUp),
        orgId,
        leadId);
    return findLead(orgId, leadId).orElseThrow();
  }

  private static String emptyToNull(String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }

  /** datetime-local / ISO strings → Postgres-friendly timestamptz input; null clears. */
  private static String normalizeFollowUp(String value) {
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    if (trimmed.isEmpty()) {
      return null;
    }
    // HTML datetime-local uses "yyyy-MM-ddTHH:mm"; Postgres accepts space separator more reliably.
    return trimmed.replace('T', ' ');
  }

  public void addActivity(
      String orgId, String leadId, String userId, String activityType, String body) {
    jdbc.update(
        """
        INSERT INTO lo_lead_activities (id, org_id, lead_id, user_id, activity_type, body)
        VALUES (?, ?, ?, ?, ?, ?)
        """,
        UUID.randomUUID().toString(),
        orgId,
        leadId,
        userId,
        activityType,
        body);
  }

  public List<Map<String, Object>> listActivities(String orgId, String leadId) {
    return jdbc.query(
        """
        SELECT id, org_id, lead_id, user_id, activity_type, body,
               CAST(created_at AS VARCHAR) AS created_at
        FROM lo_lead_activities
        WHERE org_id = ? AND lead_id = ?
        ORDER BY created_at DESC
        """,
        (rs, i) -> {
          Map<String, Object> row = new java.util.LinkedHashMap<>();
          row.put("id", rs.getString("id"));
          row.put("orgId", rs.getString("org_id"));
          row.put("leadId", rs.getString("lead_id"));
          row.put("userId", rs.getString("user_id"));
          row.put("activityType", rs.getString("activity_type"));
          row.put("body", rs.getString("body"));
          row.put("createdAt", rs.getString("created_at"));
          return row;
        },
        orgId,
        leadId);
  }

  public Map<String, Integer> pipelineCounts(String orgId) {
    Map<String, Integer> counts = new java.util.LinkedHashMap<>();
    for (String stage :
        List.of(
            "new", "contacted", "qualified", "site_visit", "negotiation", "won", "lost")) {
      counts.put(stage, 0);
    }
    jdbc.query(
        """
        SELECT COALESCE(stage, 'new') AS stage, COUNT(*) AS c
        FROM lo_leads WHERE org_id = ? GROUP BY COALESCE(stage, 'new')
        """,
        rs -> {
          counts.put(rs.getString("stage"), rs.getInt("c"));
        },
        orgId);
    return counts;
  }

  public record LaunchPlan(
      String id,
      String orgId,
      String localCampaignId,
      String name,
      String geo,
      Double budgetAmount,
      String currency,
      String landingPageUrl,
      String metaCampaignId,
      String metaAdsetId,
      String metaAdId,
      String status,
      String createdAt) {}

  public String saveLaunchPlan(Map<String, Object> plan) {
    String id = UUID.randomUUID().toString();
    jdbc.update(
        """
        INSERT INTO lo_meta_launch_plans
          (id, org_id, local_campaign_id, name, geo, budget_amount, currency, primary_text, headline,
           landing_page_url, meta_campaign_id, meta_adset_id, meta_ad_id, status)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        id,
        plan.get("orgId"),
        plan.get("localCampaignId"),
        plan.get("name"),
        plan.get("geo"),
        plan.get("budgetAmount"),
        plan.get("currency"),
        plan.get("primaryText"),
        plan.get("headline"),
        plan.get("landingPageUrl"),
        plan.get("metaCampaignId"),
        plan.get("metaAdsetId"),
        plan.get("metaAdId"),
        plan.getOrDefault("status", "created_paused"));
    return id;
  }

  public List<LaunchPlan> listLaunchPlans(String orgId) {
    return jdbc.query(
        """
        SELECT id, org_id, local_campaign_id, name, geo, budget_amount, currency,
               landing_page_url, meta_campaign_id, meta_adset_id, meta_ad_id, status, created_at
        FROM lo_meta_launch_plans
        WHERE org_id = ? AND COALESCE(status, '') <> 'deleted'
        ORDER BY created_at DESC
        LIMIT 50
        """,
        (rs, i) -> {
          var ts = rs.getTimestamp("created_at");
          return new LaunchPlan(
              rs.getString("id"),
              rs.getString("org_id"),
              rs.getString("local_campaign_id"),
              rs.getString("name"),
              rs.getString("geo"),
              rs.getObject("budget_amount") == null ? null : rs.getDouble("budget_amount"),
              rs.getString("currency"),
              rs.getString("landing_page_url"),
              rs.getString("meta_campaign_id"),
              rs.getString("meta_adset_id"),
              rs.getString("meta_ad_id"),
              rs.getString("status"),
              ts == null ? "" : ts.toInstant().toString());
        },
        orgId);
  }

  public int countLeads(String orgId) {
    Integer n =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM lo_leads WHERE org_id = ?", Integer.class, orgId);
    return n == null ? 0 : n;
  }

  /**
   * What happened to a campaign's leads after they arrived, from the CRM stages. A lead counts as a
   * site visit once it reached site visit, negotiation or won, even if it was lost later.
   */
  public record Funnel(int leads, int contacted, int siteVisits, int deals) {}

  public Map<String, Funnel> funnelByCampaign(String orgId) {
    Map<String, Funnel> out = new java.util.HashMap<>();
    jdbc.query(
        """
        SELECT l.campaign_id,
               COUNT(*) AS leads,
               SUM(CASE WHEN COALESCE(l.stage, 'new') <> 'new' THEN 1 ELSE 0 END) AS contacted,
               SUM(CASE WHEN COALESCE(l.stage, 'new') IN ('site_visit', 'negotiation', 'won')
                          OR EXISTS (
                            SELECT 1 FROM lo_lead_activities a
                            WHERE a.org_id = l.org_id AND a.lead_id = l.id
                              AND a.activity_type = 'stage_change'
                              AND (a.body LIKE ? OR a.body LIKE ? OR a.body LIKE ?))
                        THEN 1 ELSE 0 END) AS visits,
               SUM(CASE WHEN l.stage = 'won' THEN 1 ELSE 0 END) AS deals
        FROM lo_leads l
        WHERE l.org_id = ? AND l.campaign_id IS NOT NULL
        GROUP BY l.campaign_id
        """,
        rs -> {
          out.put(
              rs.getString("campaign_id"),
              new Funnel(rs.getInt("leads"), rs.getInt("contacted"), rs.getInt("visits"), rs.getInt("deals")));
        },
        "%\u2192 site_visit",
        "%\u2192 negotiation",
        "%\u2192 won",
        orgId);
    return out;
  }

  /** The Meta lead id of an Instant Form lead, or empty for website and manual leads. */
  public Optional<String> findMetaLeadgenId(String orgId, String leadId) {
    return jdbc
        .query(
            "SELECT meta_leadgen_id FROM lo_leads WHERE org_id = ? AND id = ?",
            (rs, i) -> rs.getString("meta_leadgen_id"),
            orgId,
            leadId)
        .stream()
        .filter(v -> v != null && !v.isBlank())
        .findFirst();
  }

  /** Leads per campaign id (Meta leadgen stores the Meta campaign id on the lead). */
  public Map<String, Integer> countLeadsByCampaign(String orgId) {
    Map<String, Integer> counts = new java.util.HashMap<>();
    jdbc.query(
        """
        SELECT campaign_id, COUNT(*) AS c FROM lo_leads
        WHERE org_id = ? AND campaign_id IS NOT NULL
        GROUP BY campaign_id
        """,
        rs -> {
          counts.put(rs.getString("campaign_id"), rs.getInt("c"));
        },
        orgId);
    return counts;
  }

  /** Orgs with at least one published (not deleted) Meta campaign, for background refresh. */
  public List<String> orgsWithCampaigns() {
    return jdbc.queryForList(
        """
        SELECT DISTINCT org_id FROM lo_meta_launch_plans
        WHERE meta_campaign_id IS NOT NULL AND meta_campaign_id NOT LIKE 'demo_%'
          AND COALESCE(status, '') <> 'deleted'
        """,
        String.class);
  }

  public int countLaunchPlans(String orgId) {
    Integer n =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM lo_meta_launch_plans WHERE org_id = ? AND COALESCE(status, '') <> 'deleted'",
            Integer.class,
            orgId);
    return n == null ? 0 : n;
  }

  public boolean updateLaunchPlanStatus(String orgId, String metaCampaignId, String status) {
    return jdbc.update(
            """
            UPDATE lo_meta_launch_plans SET status = ?
            WHERE org_id = ? AND meta_campaign_id = ?
            """,
            status,
            orgId,
            metaCampaignId)
        > 0;
  }

  /** One launched campaign of this org, with the copy saved at launch (or last edit). */
  public java.util.Optional<Map<String, Object>> findLaunchPlan(String orgId, String metaCampaignId) {
    List<Map<String, Object>> rows =
        jdbc.query(
            """
            SELECT id, name, geo, budget_amount, currency, primary_text, headline, landing_page_url,
                   meta_campaign_id, meta_adset_id, meta_ad_id, status, created_at
            FROM lo_meta_launch_plans
            WHERE org_id = ? AND meta_campaign_id = ?
            ORDER BY created_at DESC
            """,
            (rs, i) -> {
              Map<String, Object> m = new java.util.LinkedHashMap<>();
              m.put("id", rs.getString("id"));
              m.put("name", rs.getString("name"));
              m.put("geo", rs.getString("geo"));
              m.put(
                  "budgetAmount",
                  rs.getObject("budget_amount") == null ? null : rs.getDouble("budget_amount"));
              m.put("currency", rs.getString("currency"));
              m.put("primaryText", rs.getString("primary_text"));
              m.put("headline", rs.getString("headline"));
              m.put("landingPageUrl", rs.getString("landing_page_url"));
              m.put("metaCampaignId", rs.getString("meta_campaign_id"));
              m.put("metaAdsetId", rs.getString("meta_adset_id"));
              m.put("metaAdId", rs.getString("meta_ad_id"));
              m.put("status", rs.getString("status"));
              var ts = rs.getTimestamp("created_at");
              m.put("createdAt", ts == null ? "" : ts.toInstant().toString());
              return m;
            },
            orgId,
            metaCampaignId);
    return rows.stream().findFirst();
  }

  /** Mirrors an edit made on Meta into our record. Null arguments keep the stored value. */
  public boolean updateLaunchPlanDetails(
      String orgId,
      String metaCampaignId,
      String name,
      Double budgetAmount,
      String primaryText,
      String headline,
      String landingPageUrl) {
    return jdbc.update(
            """
            UPDATE lo_meta_launch_plans
            SET name = COALESCE(?, name),
                budget_amount = COALESCE(?, budget_amount),
                primary_text = COALESCE(?, primary_text),
                headline = COALESCE(?, headline),
                landing_page_url = COALESCE(?, landing_page_url)
            WHERE org_id = ? AND meta_campaign_id = ?
            """,
            name,
            budgetAmount,
            primaryText,
            headline,
            landingPageUrl,
            orgId,
            metaCampaignId)
        > 0;
  }

}
