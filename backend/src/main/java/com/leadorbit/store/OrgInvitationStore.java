package com.leadorbit.store;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class OrgInvitationStore {
  public record Invitation(String id, String orgId, String inviterId, String email, String role,
      String status, Instant expiresAt, Instant createdAt) {}

  private final JdbcTemplate jdbc;
  public OrgInvitationStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  public void create(String orgId, String inviterId, String email, String role,
      String tokenHash, Instant expiresAt) {
    jdbc.update("""
      INSERT INTO lo_org_invitations
        (id, org_id, invited_by, email, role, token_hash, expires_at)
      VALUES (?, ?, ?, ?, ?, ?, ?)
      """, UUID.randomUUID().toString(), orgId, inviterId, email.toLowerCase(), role,
      tokenHash, Timestamp.from(expiresAt));
  }

  public List<Invitation> list(String orgId) {
    expirePending(orgId);
    return jdbc.query("""
      SELECT id, org_id, invited_by, email, role, status, expires_at, created_at
      FROM lo_org_invitations WHERE org_id = ? ORDER BY created_at DESC
      """, (rs, i) -> map(rs), orgId);
  }

  public Optional<Invitation> findPending(String orgId, String invitationId) {
    expirePending(orgId);
    return jdbc.query("""
      SELECT id, org_id, invited_by, email, role, status, expires_at, created_at
      FROM lo_org_invitations
      WHERE org_id = ? AND id = ? AND status = 'pending'
      """, (rs, i) -> map(rs), orgId, invitationId).stream().findFirst();
  }

  public Optional<Invitation> findResendable(String orgId, String invitationId) {
    expirePending(orgId);
    return jdbc.query("""
      SELECT id, org_id, invited_by, email, role, status, expires_at, created_at
      FROM lo_org_invitations
      WHERE org_id = ? AND id = ? AND status IN ('pending', 'expired')
      """, (rs, i) -> map(rs), orgId, invitationId).stream().findFirst();
  }

  public Optional<Invitation> findByTokenHash(String tokenHash) {
    return jdbc.query("""
      SELECT id, org_id, invited_by, email, role, status, expires_at, created_at
      FROM lo_org_invitations WHERE token_hash = ?
      """, (rs, i) -> map(rs), tokenHash).stream().findFirst();
  }

  public int pendingCount(String orgId) {
    expirePending(orgId);
    Integer count = jdbc.queryForObject("""
      SELECT COUNT(*) FROM lo_org_invitations
      WHERE org_id = ? AND status = 'pending'
      """, Integer.class, orgId);
    return count == null ? 0 : count;
  }

  public boolean hasPending(String orgId, String email) {
    expirePending(orgId);
    Integer count = jdbc.queryForObject("""
      SELECT COUNT(*) FROM lo_org_invitations
      WHERE org_id = ? AND lower(email) = lower(?) AND status = 'pending'
      """, Integer.class, orgId, email);
    return count != null && count > 0;
  }

  public boolean replaceToken(String orgId, String id, String tokenHash, Instant expiresAt) {
    // Invalidate the previous generic auth token before changing the invitation's active hash.
    jdbc.update("""
      UPDATE lo_auth_tokens SET consumed_at = now()
      WHERE token_hash = (
        SELECT token_hash FROM lo_org_invitations
        WHERE org_id = ? AND id = ? AND status IN ('pending', 'expired')
      ) AND purpose = 'invite' AND consumed_at IS NULL
      """, orgId, id);
    return jdbc.update("""
      UPDATE lo_org_invitations SET token_hash = ?, expires_at = ?, status = 'pending',
        revoked_at = NULL, updated_at = now()
      WHERE org_id = ? AND id = ? AND status IN ('pending', 'expired')
      """, tokenHash, Timestamp.from(expiresAt), orgId, id) == 1;
  }

  public boolean markAcceptedByTokenHash(String tokenHash) {
    return jdbc.update("""
      UPDATE lo_org_invitations SET status = 'accepted', accepted_at = now(), updated_at = now()
      WHERE token_hash = ? AND status = 'pending' AND expires_at > now()
      """, tokenHash) == 1;
  }

  public void revoke(String orgId, String id) {
    jdbc.update("""
      UPDATE lo_auth_tokens SET consumed_at = now()
      WHERE token_hash = (
        SELECT token_hash FROM lo_org_invitations
        WHERE org_id = ? AND id = ? AND status = 'pending'
      ) AND purpose = 'invite' AND consumed_at IS NULL
      """, orgId, id);
    jdbc.update("""
      UPDATE lo_org_invitations SET status = 'revoked', revoked_at = now(), updated_at = now()
      WHERE org_id = ? AND id = ? AND status = 'pending'
      """, orgId, id);
  }

  public void revokeByTokenHash(String tokenHash) {
    jdbc.update("""
      UPDATE lo_org_invitations SET status = 'revoked', revoked_at = now(), updated_at = now()
      WHERE token_hash = ? AND status = 'pending'
      """, tokenHash);
  }

  private void expirePending(String orgId) {
    jdbc.update("""
      UPDATE lo_org_invitations SET status = 'expired', updated_at = now()
      WHERE org_id = ? AND status = 'pending' AND expires_at <= now()
      """, orgId);
  }

  private Invitation map(java.sql.ResultSet rs) throws java.sql.SQLException {
    return new Invitation(rs.getString("id"), rs.getString("org_id"),
      rs.getString("invited_by"), rs.getString("email"), rs.getString("role"),
      rs.getString("status"), rs.getTimestamp("expires_at").toInstant(),
      rs.getTimestamp("created_at").toInstant());
  }
}
