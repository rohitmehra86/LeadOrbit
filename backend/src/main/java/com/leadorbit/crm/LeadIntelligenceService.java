package com.leadorbit.crm;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.ai.AiConfigResolver;
import com.leadorbit.ai.ProviderAiGateway;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.LeadStore.Lead;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Explainable lead scoring. Rule factors always run; optional AI enrichment when BYOK is configured.
 * Predictions are labeled — never presented as observed CRM facts.
 */
@Service
public class LeadIntelligenceService {

  private final LeadStore leads;
  private final JdbcTemplate jdbc;
  private final AiConfigResolver aiConfig;
  private final ProviderAiGateway gateway;
  private final ObjectMapper mapper;

  public LeadIntelligenceService(
      LeadStore leads,
      JdbcTemplate jdbc,
      AiConfigResolver aiConfig,
      ProviderAiGateway gateway,
      ObjectMapper mapper) {
    this.leads = leads;
    this.jdbc = jdbc;
    this.aiConfig = aiConfig;
    this.gateway = gateway;
    this.mapper = mapper;
  }

  public Map<String, Object> scoreLead(String orgId, String userId, String leadId, boolean useAi)
      throws Exception {
    Lead lead =
        leads
            .findLead(orgId, leadId)
            .orElseThrow(() -> new IllegalArgumentException("Lead not found"));
    Map<String, Object> config = scoreConfig(orgId);
    int hot = ((Number) config.getOrDefault("hotThreshold", 75)).intValue();
    int warm = ((Number) config.getOrDefault("warmThreshold", 45)).intValue();
    boolean aiEnabled = Boolean.TRUE.equals(config.get("enableAi"));

    List<Map<String, Object>> factors = new ArrayList<>();
    int score = 20;
    factors.add(factor("base", 20, "Baseline enquiry score"));

    if (lead.phone() != null && !lead.phone().isBlank()) {
      score += 20;
      factors.add(factor("phone_present", 20, "Phone number provided"));
    }
    if (lead.email() != null && !lead.email().isBlank()) {
      score += 10;
      factors.add(factor("email_present", 10, "Email provided"));
    }
    if (lead.campaignId() != null && !lead.campaignId().isBlank()) {
      score += 10;
      factors.add(factor("campaign_attribution", 10, "Attributed to a campaign"));
    }
    if ("meta_instant_form".equalsIgnoreCase(lead.source())) {
      score += 15;
      factors.add(factor("instant_form", 15, "Came from Meta Instant Form"));
    }
    if (lead.propertyId() != null && !lead.propertyId().isBlank()) {
      score += 10;
      factors.add(factor("property_linked", 10, "Linked to a property"));
    }

    String intent = "general_enquiry";
    String nextAction = "Call within business hours and confirm budget + preferred size.";
    String followUp =
        "Hi "
            + (lead.fullName() == null ? "there" : lead.fullName())
            + ", thanks for your interest. When is a good time for a quick call about the project?";
    double conversionProbability = Math.min(0.85, score / 100.0);

    if (useAi && aiEnabled && aiConfig.hasAnyConfiguration(orgId, userId)) {
      try {
        var outcome =
            gateway.chatJson(
                orgId,
                userId,
                "openai",
                null,
                """
                You assist real-estate sales teams. Return JSON only.
                Never invent facts not present in the lead. Label scores as predictions.
                """,
                """
                Score this lead 0-100 and classify intent.
                Lead: name=%s email=%s phone=%s source=%s notes=%s
                Return {"score":0,"intent":"","segmentHint":"hot|warm|cold","nextAction":"","followUp":"","conversionProbability":0.0,"factors":[{"code":"","delta":0,"detail":""}]}
                """
                    .formatted(
                        lead.fullName(),
                        lead.email(),
                        lead.phone(),
                        lead.source(),
                        lead.notes()));
        Map<?, ?> parsed = mapper.readValue(outcome.content(), Map.class);
        if (parsed.get("score") instanceof Number n) {
          score = (int) Math.round((score + n.doubleValue()) / 2.0);
          factors.add(factor("ai_model", n.intValue(), "AI model contribution (prediction)"));
        }
        if (parsed.get("intent") != null) intent = String.valueOf(parsed.get("intent"));
        if (parsed.get("nextAction") != null) nextAction = String.valueOf(parsed.get("nextAction"));
        if (parsed.get("followUp") != null) followUp = String.valueOf(parsed.get("followUp"));
        if (parsed.get("conversionProbability") instanceof Number p) {
          conversionProbability = Math.max(0, Math.min(1, p.doubleValue()));
        }
      } catch (Exception ignored) {
        factors.add(factor("ai_unavailable", 0, "AI enrichment skipped — rule score only"));
      }
    }

    score = Math.max(0, Math.min(100, score));
    String segment = score >= hot ? "hot" : score >= warm ? "warm" : "cold";
    String factorsJson = mapper.writeValueAsString(factors);

    jdbc.update(
        """
        UPDATE lo_leads SET
          ai_score = ?, ai_segment = ?, ai_intent = ?, ai_conversion_probability = ?,
          ai_next_action = ?, ai_followup_suggestion = ?, ai_score_factors_json = ?,
          ai_scored_at = now()
        WHERE org_id = ? AND id = ?
        """,
        score,
        segment,
        intent,
        conversionProbability,
        nextAction,
        followUp,
        factorsJson,
        orgId,
        leadId);

    Map<String, Object> out = new LinkedHashMap<>();
    out.put("leadId", leadId);
    out.put("score", score);
    out.put("segment", segment);
    out.put("intent", intent);
    out.put("conversionProbability", conversionProbability);
    out.put("nextAction", nextAction);
    out.put("followUpSuggestion", followUp);
    out.put("factors", factors);
    out.put(
        "disclaimer",
        "AI/rule scores are predictions to assist sales — not observed conversion outcomes.");
    out.put("prediction", true);
    return out;
  }

  public Map<String, Object> applyHumanOverride(
      String orgId, String leadId, String segment, String feedback) {
    jdbc.update(
        """
        UPDATE lo_leads SET ai_human_override_segment = ?, ai_feedback = ?
        WHERE org_id = ? AND id = ?
        """,
        segment,
        feedback,
        orgId,
        leadId);
    return Map.of(
        "ok",
        true,
        "leadId",
        leadId,
        "humanOverrideSegment",
        segment,
        "note",
        "Human override stored; original AI score retained for audit.");
  }

  public Map<String, Object> scoreConfig(String orgId) {
    // Portable "insert if missing" (H2 in local dev rejects ON CONFLICT ... DO NOTHING).
    try {
      jdbc.update(
          "INSERT INTO lo_lead_score_config (org_id) SELECT ?"
              + " WHERE NOT EXISTS (SELECT 1 FROM lo_lead_score_config WHERE org_id = ?)",
          orgId,
          orgId);
    } catch (org.springframework.dao.DuplicateKeyException race) {
      // Created concurrently: fine.
    }
    return jdbc.query(
            """
            SELECT hot_threshold, warm_threshold, enable_ai FROM lo_lead_score_config WHERE org_id = ?
            """,
            (rs, i) -> {
              Map<String, Object> m = new LinkedHashMap<>();
              m.put("hotThreshold", rs.getInt("hot_threshold"));
              m.put("warmThreshold", rs.getInt("warm_threshold"));
              m.put("enableAi", rs.getBoolean("enable_ai"));
              return m;
            },
            orgId)
        .stream()
        .findFirst()
        .orElse(Map.of("hotThreshold", 75, "warmThreshold", 45, "enableAi", true));
  }

  public Map<String, Object> updateConfig(
      String orgId, int hot, int warm, boolean enableAi) {
    scoreConfig(orgId);
    jdbc.update(
        """
        UPDATE lo_lead_score_config SET hot_threshold = ?, warm_threshold = ?, enable_ai = ?, updated_at = now()
        WHERE org_id = ?
        """,
        hot,
        warm,
        enableAi,
        orgId);
    return scoreConfig(orgId);
  }

  private static Map<String, Object> factor(String code, int delta, String detail) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("code", code);
    m.put("delta", delta);
    m.put("detail", detail);
    return m;
  }
}
