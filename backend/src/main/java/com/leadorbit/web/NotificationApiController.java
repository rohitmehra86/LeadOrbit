package com.leadorbit.web;

import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.NotificationStore;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/orgs/{orgId}/notifications")
public class NotificationApiController {

  private final OrgAccessService access;
  private final NotificationStore notifications;

  public NotificationApiController(OrgAccessService access, NotificationStore notifications) {
    this.access = access;
    this.notifications = notifications;
  }

  @GetMapping
  public Map<String, Object> list(@PathVariable String orgId) {
    String userId = access.requireMembership(orgId);
    return Map.of(
        "items",
        notifications.list(orgId, userId, 50),
        "unread",
        notifications.unreadCount(orgId, userId));
  }

  @PostMapping("/{id}/read")
  public Map<String, Object> markRead(@PathVariable String orgId, @PathVariable String id) {
    String userId = access.requireMembership(orgId);
    notifications.markRead(orgId, userId, id);
    return Map.of("ok", true);
  }

  @PostMapping("/read-all")
  public Map<String, Object> markAll(@PathVariable String orgId) {
    String userId = access.requireMembership(orgId);
    notifications.markAllRead(orgId, userId);
    return Map.of("ok", true);
  }

  @GetMapping("/prefs")
  public Map<String, Object> getPrefs(@PathVariable String orgId) {
    String userId = access.requireMembership(orgId);
    return notifications.prefs(orgId, userId);
  }

  @PutMapping("/prefs")
  public Map<String, Object> putPrefs(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) {
    String userId = access.requireMembership(orgId);
    return notifications.updatePrefs(orgId, userId, body);
  }
}
