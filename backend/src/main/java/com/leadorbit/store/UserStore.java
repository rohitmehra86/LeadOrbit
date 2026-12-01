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

  public List<Membership> listMemberships(String userId) {
    return jdbc.query(
        """
        SELECT m.org_id, o.name AS org_name, m.role
        FROM lo_org_members m
        JOIN lo_orgs o ON o.id = m.org_id
        WHERE m.user_id = ?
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
