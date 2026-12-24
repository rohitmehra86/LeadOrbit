package com.leadorbit.store;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class LeadShareStore {

  private final JdbcTemplate jdbc;

  public LeadShareStore(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public boolean tablesReady() {
    try {
      jdbc.queryForObject("SELECT COUNT(*) FROM lo_lead_shares", Integer.class);
      return true;
    } catch (Exception e) {
      return false;
    }
  }

  public boolean sharedWith(String orgId, String leadId, String userId, Set<String> teamIds) {
    if (!tablesReady()) {
      return false;
    }
    Integer direct =
        jdbc.queryForObject(
            """
            SELECT COUNT(*) FROM lo_lead_shares
            WHERE org_id = ? AND lead_id = ? AND user_id = ?
            """,
            Integer.class,
            orgId,
            leadId,
            userId);
    if (direct != null && direct > 0) {
      return true;
    }
    if (teamIds == null || teamIds.isEmpty()) {
      return false;
    }
    String placeholders = String.join(",", teamIds.stream().map(t -> "?").toList());
    java.util.ArrayList<Object> args = new java.util.ArrayList<>();
    args.add(orgId);
    args.add(leadId);
    args.addAll(teamIds);
    Integer team =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM lo_lead_shares WHERE org_id = ? AND lead_id = ? AND team_id IN ("
                + placeholders
                + ")",
            Integer.class,
            args.toArray());
    return team != null && team > 0;
  }

  public String shareWithUser(String orgId, String leadId, String userId, String sharedBy) {
    return insert(orgId, leadId, userId, null, sharedBy);
  }

  public String shareWithTeam(String orgId, String leadId, String teamId, String sharedBy) {
    return insert(orgId, leadId, null, teamId, sharedBy);
  }

  public List<Map<String, Object>> list(String orgId, String leadId) {
    if (!tablesReady()) {
      return List.of();
    }
    return jdbc.query(
        """
        SELECT id, user_id, team_id, shared_by, created_at
        FROM lo_lead_shares WHERE org_id = ? AND lead_id = ?
        ORDER BY created_at
        """,
        (rs, i) -> {
          Map<String, Object> row = new LinkedHashMap<>();
          row.put("id", rs.getString("id"));
          row.put("userId", rs.getString("user_id"));
          row.put("teamId", rs.getString("team_id"));
          row.put("sharedBy", rs.getString("shared_by"));
          row.put("createdAt", String.valueOf(rs.getTimestamp("created_at")));
          return row;
        },
        orgId,
        leadId);
  }

  public boolean delete(String orgId, String leadId, String shareId) {
    if (!tablesReady()) {
      return false;
    }
    return jdbc.update(
            "DELETE FROM lo_lead_shares WHERE org_id = ? AND lead_id = ? AND id = ?",
            orgId,
            leadId,
            shareId)
        > 0;
  }

  private String insert(String orgId, String leadId, String userId, String teamId, String sharedBy) {
    List<String> existing =
        jdbc.query(
            """
            SELECT id FROM lo_lead_shares
            WHERE org_id = ? AND lead_id = ?
              AND ((? IS NOT NULL AND user_id = ?) OR (? IS NOT NULL AND team_id = ?))
            """,
            (rs, i) -> rs.getString(1),
            orgId,
            leadId,
            userId,
            userId,
            teamId,
            teamId);
    if (!existing.isEmpty()) {
      return existing.get(0);
    }
    String id = UUID.randomUUID().toString();
    jdbc.update(
        """
        INSERT INTO lo_lead_shares (id, org_id, lead_id, user_id, team_id, shared_by)
        VALUES (?, ?, ?, ?, ?, ?)
        """,
        id,
        orgId,
        leadId,
        userId,
        teamId,
        sharedBy);
    return id;
  }
}
