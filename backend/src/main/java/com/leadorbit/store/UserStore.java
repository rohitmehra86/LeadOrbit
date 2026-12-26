package com.leadorbit.store;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class UserStore {

  public record User(String id, String email, String passwordHash, String fullName) {}

  public record Membership(String orgId, String orgName, String role) {}

  public record UserSecurity(
      boolean emailVerified,
      boolean deactivated,
      boolean mfaEnabled,
      String mfaSecretEnc,
      String googleSub) {}

  private final JdbcTemplate jdbc;

  public UserStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public User create(String email, String passwordHash, String fullName) {
    String id = UUID.randomUUID().toString();
    jdbc.update(
        "INSERT INTO lo_users (id, email, password_hash, full_name) VALUES (?, ?, ?, ?)",
        id,
        email.toLowerCase(),
        passwordHash,
        fullName);
    return new User(id, email.toLowerCase(), passwordHash, fullName);
  }

  public Optional<User> findByEmail(String email) {
    return jdbc
        .query(
            "SELECT id, email, password_hash, full_name FROM lo_users WHERE email = ?",
            (rs, i) ->
                new User(
                    rs.getString("id"),
                    rs.getString("email"),
                    rs.getString("password_hash"),
                    rs.getString("full_name")),
            email.toLowerCase())
        .stream()
        .findFirst();
  }

  public Optional<User> findByAuthUserId(String authUserId) {
    if (authUserId == null || authUserId.isBlank()) {
      return Optional.empty();
    }
    try {
      return jdbc
          .query(
              "SELECT id, email, password_hash, full_name FROM lo_users WHERE auth_user_id = ?",
              (rs, i) ->
                  new User(
                      rs.getString("id"),
                      rs.getString("email"),
                      rs.getString("password_hash"),
                      rs.getString("full_name")),
              authUserId)
          .stream()
          .findFirst();
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  public void linkAuthUser(String userId, String authUserId) {
    jdbc.update("UPDATE lo_users SET auth_user_id = ? WHERE id = ?", authUserId, userId);
  }

  public Optional<String> authUserId(String userId) {
    try {
      return jdbc
          .query(
              "SELECT auth_user_id FROM lo_users WHERE id = ?",
              (rs, i) -> rs.getString(1),
              userId)
          .stream()
          .filter(v -> v != null && !v.isBlank())
          .findFirst();
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  public List<User> listUsersMissingAuthLink() {
    try {
      return jdbc.query(
          """
          SELECT id, email, password_hash, full_name
          FROM lo_users
          WHERE auth_user_id IS NULL OR auth_user_id = ''
          ORDER BY email
          """,
          (rs, i) ->
              new User(
                  rs.getString("id"),
                  rs.getString("email"),
                  rs.getString("password_hash"),
                  rs.getString("full_name")));
    } catch (Exception e) {
      return List.of();
    }
  }

  public Optional<User> findById(String id) {
    return jdbc
        .query(
            "SELECT id, email, password_hash, full_name FROM lo_users WHERE id = ?",
            (rs, i) ->
                new User(
                    rs.getString("id"),
                    rs.getString("email"),
                    rs.getString("password_hash"),
                    rs.getString("full_name")),
            id)
        .stream()
        .findFirst();
  }

  public String createOrg(String name) {
    String id = UUID.randomUUID().toString();
    jdbc.update("INSERT INTO lo_orgs (id, name) VALUES (?, ?)", id, name);
    return id;
  }

  public void addMember(String orgId, String userId, String role) {
    jdbc.update(
        "INSERT INTO lo_org_members (org_id, user_id, role) VALUES (?, ?, ?)",
        orgId,
        userId,
        role);
  }

  public Optional<String> roleInOrg(String orgId, String userId) {
    return jdbc
        .query(
            "SELECT role FROM lo_org_members WHERE org_id = ? AND user_id = ?",
            (rs, i) -> rs.getString("role"),
            orgId,
            userId)
        .stream()
        .findFirst();
  }

  public boolean isMember(String orgId, String userId) {
    return roleInOrg(orgId, userId).isPresent();
  }

  public boolean isActiveMember(String orgId, String userId) {
    if (!isMember(orgId, userId)) {
      return false;
    }
    try {
      String status =
          jdbc.query(
                  "SELECT COALESCE(status, 'active') FROM lo_org_members WHERE org_id = ? AND user_id = ?",
                  (rs, i) -> rs.getString(1),
                  orgId,
                  userId)
              .stream()
              .findFirst()
              .orElse("active");
      return "active".equalsIgnoreCase(status);
    } catch (Exception e) {
      return true;
    }
  }

  public boolean isOrgActive(String orgId) {
    return jdbc.query(
        "SELECT deleted_at FROM lo_orgs WHERE id = ?",
        (rs, i) -> rs.getTimestamp("deleted_at") == null,
        orgId).stream().findFirst().orElse(false);
  }

  public List<Membership> listMemberships(String userId) {
    return jdbc.query(
        """
        SELECT m.org_id, o.name AS org_name, m.role
        FROM lo_org_members m
        JOIN lo_orgs o ON o.id = m.org_id
        WHERE m.user_id = ? AND o.deleted_at IS NULL
          AND COALESCE(m.status, 'active') = 'active'
        ORDER BY o.name
        """,
        (rs, i) ->
            new Membership(rs.getString("org_id"), rs.getString("org_name"), rs.getString("role")),
        userId);
  }

  public List<User> listOrgMembers(String orgId) {
    return jdbc.query(
        """
        SELECT u.id, u.email, u.password_hash, u.full_name
        FROM lo_users u
        JOIN lo_org_members m ON m.user_id = u.id
        WHERE m.org_id = ?
        ORDER BY u.full_name
        """,
        (rs, i) ->
            new User(
                rs.getString("id"),
                rs.getString("email"),
                rs.getString("password_hash"),
                rs.getString("full_name")),
        orgId);
  }

  public void audit(String orgId, String userId, String action, String detail) {
    jdbc.update(
        "INSERT INTO lo_audit_log (id, org_id, user_id, action, detail) VALUES (?, ?, ?, ?, ?)",
        UUID.randomUUID().toString(),
        orgId,
        userId,
        action,
        detail);
  }

  public void updatePassword(String userId, String passwordHash) {
    jdbc.update("UPDATE lo_users SET password_hash = ? WHERE id = ?", passwordHash, userId);
  }

  public boolean isDeactivated(String userId) {
    try {
      Boolean flag =
          jdbc.query(
                  "SELECT deactivated_at FROM lo_users WHERE id = ?",
                  (rs, i) -> rs.getTimestamp("deactivated_at") != null,
                  userId)
              .stream()
              .findFirst()
              .orElse(false);
      return Boolean.TRUE.equals(flag);
    } catch (Exception e) {
      return false;
    }
  }

  public void setDeactivated(String userId, boolean deactivated) {
    jdbc.update(
        deactivated
            ? "UPDATE lo_users SET deactivated_at = CURRENT_TIMESTAMP WHERE id = ?"
            : "UPDATE lo_users SET deactivated_at = NULL WHERE id = ?",
        userId);
  }

  public void touchLastLogin(String userId) {
    try {
      jdbc.update("UPDATE lo_users SET last_login_at = CURRENT_TIMESTAMP WHERE id = ?", userId);
    } catch (Exception ignored) {
    }
  }

  public UserSecurity security(String userId) {
    try {
      return jdbc
          .query(
              """
              SELECT email_verified, deactivated_at, mfa_enabled, mfa_secret_enc, google_sub
              FROM lo_users WHERE id = ?
              """,
              (rs, i) ->
                  new UserSecurity(
                      rs.getBoolean("email_verified"),
                      rs.getTimestamp("deactivated_at") != null,
                      rs.getBoolean("mfa_enabled"),
                      rs.getString("mfa_secret_enc"),
                      rs.getString("google_sub")),
              userId)
          .stream()
          .findFirst()
          .orElse(new UserSecurity(false, false, false, null, null));
    } catch (Exception e) {
      return new UserSecurity(false, false, false, null, null);
    }
  }

  public void saveMfaSecret(String userId, String encryptedSecret) {
    jdbc.update(
        "UPDATE lo_users SET mfa_secret_enc = ?, mfa_enabled = FALSE WHERE id = ?",
        encryptedSecret,
        userId);
  }

  public void enableMfa(String userId) {
    jdbc.update("UPDATE lo_users SET mfa_enabled = TRUE WHERE id = ?", userId);
  }

  public void disableMfa(String userId) {
    jdbc.update(
        "UPDATE lo_users SET mfa_enabled = FALSE, mfa_secret_enc = NULL WHERE id = ?", userId);
  }

  public void bindGoogle(String userId, String googleSub) {
    jdbc.update("UPDATE lo_users SET google_sub = ? WHERE id = ?", googleSub, userId);
  }

  public Optional<User> findByGoogleSub(String googleSub) {
    try {
      return jdbc
          .query(
              "SELECT id, email, password_hash, full_name FROM lo_users WHERE google_sub = ?",
              (rs, i) ->
                  new User(
                      rs.getString("id"),
                      rs.getString("email"),
                      rs.getString("password_hash"),
                      rs.getString("full_name")),
              googleSub)
          .stream()
          .findFirst();
    } catch (Exception e) {
      return Optional.empty();
    }
  }

  public java.util.List<java.util.Map<String, Object>> listAuthActivity(String userId, int limit) {
    try {
      return jdbc.query(
          """
          SELECT id, action, detail, created_at
          FROM lo_audit_log
          WHERE user_id = ? AND action LIKE 'auth.%'
          ORDER BY created_at DESC
          LIMIT ?
          """,
          (rs, i) -> {
            java.util.Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("id", rs.getString("id"));
            row.put("action", rs.getString("action"));
            row.put("detail", rs.getString("detail"));
            row.put("createdAt", String.valueOf(rs.getTimestamp("created_at")));
            return row;
          },
          userId,
          limit);
    } catch (Exception e) {
      return java.util.List.of();
    }
  }

  public void markEmailVerified(String userId) {
    try {
      jdbc.update(
          """
          UPDATE lo_users
          SET email_verified = TRUE, email_verified_at = CURRENT_TIMESTAMP
          WHERE id = ?
          """,
          userId);
    } catch (Exception ignored) {
      // column may be missing on older DBs
    }
  }
}
