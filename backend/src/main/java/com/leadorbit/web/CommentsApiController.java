package com.leadorbit.web;

import com.leadorbit.meta.MetaCommentsService;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.UserStore;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Comment inbox: read and answer comments on the org's Facebook ads from LeadOrbit. */
@RestController
public class CommentsApiController {

  private final OrgAccessService access;
  private final com.leadorbit.security.AuthorizationService authz;
  private final MetaCommentsService comments;
  private final UserStore users;

  public CommentsApiController(
      OrgAccessService access,
      com.leadorbit.security.AuthorizationService authz,
      MetaCommentsService comments,
      UserStore users) {
    this.access = access;
    this.authz = authz;
    this.comments = comments;
    this.users = users;
  }

  @GetMapping("/api/v1/orgs/{orgId}/comments")
  public Map<String, Object> list(
      @PathVariable String orgId, @RequestParam(required = false) String campaignId) {
    authz.requireAnyPermission(orgId, "ads.view", "leads.view_customer_conversations");
    return comments.list(orgId, campaignId == null || campaignId.isBlank() ? null : campaignId.trim());
  }

  @PostMapping("/api/v1/orgs/{orgId}/comments/reply")
  public Map<String, Object> reply(@PathVariable String orgId, @RequestBody Map<String, Object> body) {
    String userId = authz.requireAuthenticatedPermission(orgId, "ads.edit").userId();
    String postId = str(body.get("postId"));
    String commentId = str(body.get("commentId"));
    Map<String, Object> out = comments.reply(orgId, postId, commentId, str(body.get("message")));
    users.audit(orgId, userId, "meta.comment.reply", commentId);
    return out;
  }

  /** 403 with a code the UI uses to offer "copy and reply on Facebook" instead. */
  @ExceptionHandler(MetaCommentsService.NeedsPermission.class)
  public ResponseEntity<Map<String, Object>> needsPermission(MetaCommentsService.NeedsPermission e) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("type", "https://leadorbit.dev/problems/meta-permission");
    body.put("title", "Reply permission missing");
    body.put("status", HttpStatus.FORBIDDEN.value());
    body.put("detail", e.getMessage());
    body.put("code", "needs_permission");
    body.put("permission", MetaCommentsService.REPLY_PERMISSION);
    return ResponseEntity.status(HttpStatus.FORBIDDEN)
        .header("Content-Type", "application/problem+json")
        .body(body);
  }

  private static String str(Object o) {
    return o == null ? "" : String.valueOf(o).trim();
  }
}
