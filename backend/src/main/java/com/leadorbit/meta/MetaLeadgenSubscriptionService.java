package com.leadorbit.meta;

import com.leadorbit.config.MetaProperties;
import com.leadorbit.store.MetaConnectionStore;
import com.leadorbit.store.UserStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class MetaLeadgenSubscriptionService {

  public static final String STATUS_NONE = "none";
  public static final String STATUS_SUBSCRIBING = "subscribing";
  public static final String STATUS_SUBSCRIBED = "subscribed";
  public static final String STATUS_FAILED = "failed";
  public static final String STATUS_REAUTH = "reauth_required";

  private final MetaConnectionStore connections;
  private final MetaGraphClient graph;
  private final MetaProperties meta;
  private final UserStore users;

  public MetaLeadgenSubscriptionService(
      MetaConnectionStore connections,
      MetaGraphClient graph,
      MetaProperties meta,
      UserStore users) {
    this.connections = connections;
    this.graph = graph;
    this.meta = meta;
    this.users = users;
  }

  /** After Page connection save: persist Page token and subscribe leadgen. */
  public Map<String, Object> subscribeAfterPageSave(
      String orgId, String userId, String userAccessToken, String pageId, boolean demo) {
    connections.updateLeadgenSubscription(
        orgId, STATUS_SUBSCRIBING, null, null, null, "in_progress", false);

    if (demo || MetaDemoSupport.isDemoToken(userAccessToken)) {
      connections.savePageAccessToken(orgId, pageId, MetaDemoSupport.DEMO_TOKEN);
      connections.updateLeadgenSubscription(
          orgId, STATUS_SUBSCRIBED, "leadgen", null, null, "idle", true);
      users.audit(orgId, userId, "meta.leadgen.subscribe", "demo subscribed");
      return statusMap(orgId, "Demo Page marked subscribed (no live Graph call)");
    }

    try {
      requireLeadgenPermissions(userAccessToken);
    } catch (InsufficientMetaPermissionException e) {
      connections.updateLeadgenSubscription(
          orgId, STATUS_REAUTH, null, "permission", e.getMessage(), "needs_reauth", false);
      throw e;
    }

    String pageTok;
    try {
      pageTok =
          graph
              .resolvePageAccessToken(userAccessToken, pageId)
              .orElseThrow(
                  () ->
                      new IllegalStateException(
                          "Page access token unavailable — reconnect Meta and re-select the Page"));
      if (!graph.ownsPage(userAccessToken, pageId)) {
        throw new IllegalArgumentException("Selected Page is not authorized for this Meta user");
      }
    } catch (InsufficientMetaPermissionException e) {
      throw e;
    } catch (Exception e) {
      connections.updateLeadgenSubscription(
          orgId,
          STATUS_FAILED,
          null,
          "page_token",
          safeMsg(e),
          "retryable",
          false);
      throw new IllegalStateException(safeMsg(e), e);
    }

    connections.savePageAccessToken(orgId, pageId, pageTok);
    return subscribeWithStoredPageToken(orgId, userId, pageId, pageTok);
  }

  public Map<String, Object> retrySubscription(String orgId, String userId) {
    var conn =
        connections
            .findSecrets(orgId)
            .orElseThrow(() -> new IllegalStateException("Connect Meta first"));
    if (conn.pageId() == null || conn.pageId().isBlank()) {
      throw new IllegalStateException("Select a Facebook Page before retrying subscription");
    }
    connections.updateLeadgenSubscription(
        orgId, STATUS_SUBSCRIBING, null, null, null, "in_progress", false);

    if (MetaDemoSupport.isDemoToken(conn.accessToken())) {
      return subscribeAfterPageSave(orgId, userId, conn.accessToken(), conn.pageId(), true);
    }

    String pageTok =
        connections
            .findPageAccessToken(orgId)
            .orElseGet(
                () -> {
                  try {
                    return graph
                        .resolvePageAccessToken(conn.accessToken(), conn.pageId())
                        .orElse(null);
                  } catch (Exception e) {
                    return null;
                  }
                });
    if (pageTok == null || pageTok.isBlank()) {
      connections.updateLeadgenSubscription(
          orgId,
          STATUS_REAUTH,
          null,
          "page_token",
          "Page access token missing or expired — reconnect Meta",
          "needs_reauth",
          false);
      throw new InsufficientMetaPermissionException(
          "Page access token missing or expired. Reconnect Meta and re-authorize with Page permissions.");
    }
    connections.savePageAccessToken(orgId, conn.pageId(), pageTok);
    try {
      requireLeadgenPermissions(conn.accessToken());
    } catch (InsufficientMetaPermissionException e) {
      connections.updateLeadgenSubscription(
          orgId, STATUS_REAUTH, null, "permission", e.getMessage(), "needs_reauth", false);
      throw e;
    }
    return subscribeWithStoredPageToken(orgId, userId, conn.pageId(), pageTok);
  }

  public Map<String, Object> verifySubscription(String orgId) {
    var conn =
        connections
            .findSecrets(orgId)
            .orElseThrow(() -> new IllegalStateException("Connect Meta first"));
    if (conn.pageId() == null || conn.pageId().isBlank()) {
      return statusMap(orgId, "No Page connected");
    }
    if (MetaDemoSupport.isDemoToken(conn.accessToken())) {
      connections.updateLeadgenSubscription(
          orgId, STATUS_SUBSCRIBED, "leadgen", null, null, "idle", true);
      return statusMap(orgId, "Demo subscription verified");
    }
    String pageTok =
        connections
            .findPageAccessToken(orgId)
            .orElseThrow(
                () ->
                    new IllegalStateException(
                        "Page access token not stored — retry subscription or reconnect Meta"));
    try {
      var result =
          graph.verifyPageLeadgenSubscription(conn.pageId(), pageTok, meta.appId());
      if (result.leadgenSubscribed()) {
        connections.updateLeadgenSubscription(
            orgId, STATUS_SUBSCRIBED, "leadgen", null, null, "idle", true);
      } else {
        connections.updateLeadgenSubscription(
            orgId,
            STATUS_FAILED,
            null,
            result.errorCode() == null ? "not_subscribed" : String.valueOf(result.errorCode()),
            result.rawMessage(),
            "retryable",
            false);
      }
      return statusMap(orgId, result.rawMessage());
    } catch (Exception e) {
      connections.updateLeadgenSubscription(
          orgId, STATUS_FAILED, null, "verify", safeMsg(e), "retryable", false);
      throw new IllegalStateException(safeMsg(e), e);
    }
  }

  public Map<String, Object> statusMap(String orgId, String detail) {
    var sub = connections.readLeadgenSubscription(orgId);
    var pub = connections.toPublic(orgId);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("orgId", orgId);
    out.put("pageId", pub.pageId());
    out.put("status", sub.status());
    out.put("subscribedFields", sub.subscribedFields());
    out.put("lastAttemptAt", sub.lastAttemptAt() == null ? null : sub.lastAttemptAt().toString());
    out.put(
        "lastSuccessAt", sub.lastSuccessAt() == null ? null : sub.lastSuccessAt().toString());
    out.put("lastErrorCode", sub.lastErrorCode());
    out.put("lastErrorMessage", sub.lastErrorMessage());
    out.put("retryStatus", sub.retryStatus());
    out.put("pageAccessTokenPresent", sub.pageAccessTokenPresent());
    out.put("leadIntegrationReady", STATUS_SUBSCRIBED.equals(sub.status()));
    out.put("detail", detail);
    return out;
  }

  private Map<String, Object> subscribeWithStoredPageToken(
      String orgId, String userId, String pageId, String pageTok) {
    try {
      var sub = graph.subscribePageLeadgen(pageId, pageTok);
      if (!sub.success()) {
        String status =
            isPermissionError(sub.errorCode(), sub.rawMessage()) ? STATUS_REAUTH : STATUS_FAILED;
        connections.updateLeadgenSubscription(
            orgId,
            status,
            null,
            sub.errorCode() == null ? "subscribe" : String.valueOf(sub.errorCode()),
            sub.rawMessage(),
            STATUS_REAUTH.equals(status) ? "needs_reauth" : "retryable",
            false);
        throw new IllegalStateException(
            sub.rawMessage() == null ? "Page leadgen subscription failed" : sub.rawMessage());
      }
      var verify = graph.verifyPageLeadgenSubscription(pageId, pageTok, meta.appId());
      if (!verify.leadgenSubscribed()) {
        connections.updateLeadgenSubscription(
            orgId,
            STATUS_FAILED,
            null,
            "verify",
            verify.rawMessage(),
            "retryable",
            false);
        throw new IllegalStateException(
            "Meta did not confirm leadgen subscription: " + verify.rawMessage());
      }
      connections.updateLeadgenSubscription(
          orgId, STATUS_SUBSCRIBED, "leadgen", null, null, "idle", true);
      users.audit(orgId, userId, "meta.leadgen.subscribe", "page=" + pageId);
      return statusMap(orgId, "Page subscribed to leadgen");
    } catch (InsufficientMetaPermissionException e) {
      throw e;
    } catch (IllegalStateException e) {
      throw e;
    } catch (Exception e) {
      connections.updateLeadgenSubscription(
          orgId, STATUS_FAILED, null, "subscribe", safeMsg(e), "retryable", false);
      throw new IllegalStateException(safeMsg(e), e);
    }
  }

  private void requireLeadgenPermissions(String userAccessToken) {
    if (!meta.platformAppReady()) {
      throw new IllegalStateException("Meta platform app is not configured");
    }
    Set<String> granted;
    try {
      granted = graph.listGrantedScopes(meta.appId(), meta.appSecret(), userAccessToken);
    } catch (Exception e) {
      // If debug_token fails, continue but still attempt subscribe — Graph will reject if needed.
      return;
    }
    if (granted.isEmpty()) {
      return;
    }
    List<String> missing = new ArrayList<>();
    for (String need : MetaOAuthService.LEADGEN_SUBSCRIPTION_PERMISSIONS) {
      if (!granted.contains(need)) {
        missing.add(need);
      }
    }
    if (!missing.isEmpty()) {
      throw new InsufficientMetaPermissionException(
          "Meta authorization is missing required Page permissions: "
              + String.join(", ", missing)
              + ". Reconnect Meta and approve pages_manage_metadata, pages_show_list, and leads_retrieval.");
    }
  }

  private static boolean isPermissionError(Integer code, String message) {
    if (code != null && (code == 200 || code == 10 || code == 190)) {
      return true;
    }
    if (message == null) return false;
    String m = message.toLowerCase();
    return m.contains("permission") || m.contains("(#200)") || m.contains("oauth");
  }

  private static String safeMsg(Throwable e) {
    String m = e.getMessage();
    if (m == null || m.isBlank()) return "Meta subscription error";
    // Never echo token-looking substrings
    if (m.toLowerCase().contains("access_token") || m.toLowerCase().contains("bearer")) {
      return "Meta Graph request failed";
    }
    return m.length() > 500 ? m.substring(0, 500) : m;
  }
}
