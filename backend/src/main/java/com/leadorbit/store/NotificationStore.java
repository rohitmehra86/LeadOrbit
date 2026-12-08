package com.leadorbit.store;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class NotificationStore {

  public record Notification(
      String id,
      String orgId,
      String userId,
      String title,
      String body,
      String kind,
      String readAt,
      String createdAt) {}

  private final JdbcTemplate jdbc;

  public NotificationStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public Notification create(
      String orgId, String userId, String kind, String title, String body) {
    String id = UUID.randomUUID().toString();
    jdbc.update(
        """
        INSERT INTO lo_notifications (id, org_id, user_id, title, body, kind)
        VALUES (?, ?, ?, ?, ?, ?)
        """,
        id,
        orgId,
        userId,
        title,
        body,
        kind == null ? "info" : kind);
    return list(orgId, userId, 1).stream().findFirst().orElseThrow();
  }

  /** Fan-out to all org members (in-app). Email delivery is separate and config-gated. */
  public int notifyOrg(String orgId, String kind, String title, String body) {
    List<String> members =
        jdbc.query(
            "SELECT user_id FROM lo_org_members WHERE org_id = ?",
            (rs, i) -> rs.getString("user_id"),
            orgId);
    int n = 0;
    for (String userId : members) {
      create(orgId, userId, kind, title, body);
      n++;
    }
    return n;
  }

  public List<Notification> list(String orgId, String userId, int limit) {
    return jdbc.query(
        """
        SELECT id, org_id, user_id, title, body, kind,
               CAST(read_at AS VARCHAR) AS read_at,
               CAST(created_at AS VARCHAR) AS created_at
        FROM lo_notifications
        WHERE org_id = ? AND user_id = ?
        ORDER BY created_at DESC
        LIMIT ?
        """,
        (rs, i) ->
            new Notification(
                rs.getString("id"),
                rs.getString("org_id"),
                rs.getString("user_id"),
                rs.getString("title"),
                rs.getString("body"),
                rs.getString("kind"),
                rs.getString("read_at"),
                rs.getString("created_at")),
        orgId,
        userId,
        Math.min(100, Math.max(1, limit)));
  }

  public int unreadCount(String orgId, String userId) {
    Integer n =
        jdbc.queryForObject(
            """
            SELECT COUNT(*) FROM lo_notifications
            WHERE org_id = ? AND user_id = ? AND read_at IS NULL
            """,
            Integer.class,
            orgId,
            userId);
    return n == null ? 0 : n;
  }

  public void markRead(String orgId, String userId, String id) {
    jdbc.update(
        """
        UPDATE lo_notifications SET read_at = CURRENT_TIMESTAMP
        WHERE org_id = ? AND user_id = ? AND id = ?
        """,
        orgId,
        userId,
        id);
  }

  public void markAllRead(String orgId, String userId) {
    jdbc.update(
        """
        UPDATE lo_notifications SET read_at = CURRENT_TIMESTAMP
        WHERE org_id = ? AND user_id = ? AND read_at IS NULL
        """,
        orgId,
        userId);
  }

  public Map<String, Object> prefs(String orgId, String userId) {
    // Portable "insert if missing" (H2 in local dev rejects ON CONFLICT ... DO NOTHING).
    try {
      jdbc.update(
          """
          INSERT INTO lo_notification_prefs (org_id, user_id)
          SELECT ?, ? WHERE NOT EXISTS
            (SELECT 1 FROM lo_notification_prefs WHERE org_id = ? AND user_id = ?)
          """,
          orgId,
          userId,
          orgId,
          userId);
    } catch (org.springframework.dao.DuplicateKeyException race) {
      // Created concurrently: fine.
    }
    return jdbc
        .query(
            """
            SELECT email_leads, email_campaigns, email_billing, email_ai_jobs, in_app_enabled
            FROM lo_notification_prefs WHERE org_id = ? AND user_id = ?
            """,
            (rs, i) ->
                Map.<String, Object>of(
                    "emailLeads",
                    rs.getBoolean("email_leads"),
                    "emailCampaigns",
                    rs.getBoolean("email_campaigns"),
                    "emailBilling",
                    rs.getBoolean("email_billing"),
                    "emailAiJobs",
                    rs.getBoolean("email_ai_jobs"),
                    "inAppEnabled",
                    rs.getBoolean("in_app_enabled")),
            orgId,
            userId)
        .stream()
        .findFirst()
        .orElse(
            Map.of(
                "emailLeads",
                true,
                "emailCampaigns",
                true,
                "emailBilling",
                true,
                "emailAiJobs",
                true,
                "inAppEnabled",
                true));
  }

  public Map<String, Object> updatePrefs(String orgId, String userId, Map<String, Object> body) {
    prefs(orgId, userId);
    jdbc.update(
        """
        UPDATE lo_notification_prefs SET
          email_leads = ?, email_campaigns = ?, email_billing = ?, email_ai_jobs = ?,
          in_app_enabled = ?, updated_at = CURRENT_TIMESTAMP
        WHERE org_id = ? AND user_id = ?
        """,
        bool(body.get("emailLeads"), true),
        bool(body.get("emailCampaigns"), true),
        bool(body.get("emailBilling"), true),
        bool(body.get("emailAiJobs"), true),
        bool(body.get("inAppEnabled"), true),
        orgId,
        userId);
    return prefs(orgId, userId);
  }

  private static boolean bool(Object v, boolean fallback) {
    if (v instanceof Boolean b) return b;
    if (v == null) return fallback;
    return !"false".equalsIgnoreCase(String.valueOf(v));
  }
}
