package com.leadorbit.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.ai.OpenAiClient;
import com.leadorbit.billing.QuotaService;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.AiUsageStore;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.PropertyStore;
import com.leadorbit.store.UserStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AiApiController {

  private final OrgAccessService access;
  private final UserStore users;
  private final AiUsageStore usage;
  private final OpenAiClient openai;
  private final ObjectMapper mapper;
  private final PropertyStore properties;
  private final LeadStore leads;
  private final JdbcTemplate jdbc;
  private final QuotaService quotas;

  public AiApiController(
      OrgAccessService access,
      UserStore users,
      AiUsageStore usage,
      OpenAiClient openai,
      ObjectMapper mapper,
      PropertyStore properties,
      LeadStore leads,
      JdbcTemplate jdbc,
      QuotaService quotas) {
    this.access = access;
    this.users = users;
    this.usage = usage;
    this.openai = openai;
    this.mapper = mapper;
    this.properties = properties;
    this.leads = leads;
    this.jdbc = jdbc;
    this.quotas = quotas;
  }

  @PostMapping("/api/v1/orgs/{orgId}/ai/campaign-copilot")
  public Map<String, Object> campaignCopilot(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) throws Exception {
    String userId = access.requireMembership(orgId);
    quotas.assertCanUseAi(orgId);
    String property = str(body.get("property"), "Property");
    String objective = str(body.get("objective"), "lead_generation");
    String location = str(body.get("location"), "India");
    String budget = str(body.get("budget"), "unspecified");
    String duration = str(body.get("duration"), "14 days");
    String segment = str(body.get("segment"), "home seekers");
    String goals = str(body.get("goals"), "qualified website leads");

    String system =
        """
        You are LeadOrbit Campaign Copilot for Meta real-estate ads.
        Respect Meta housing Special Ad Category restrictions.
        Do not invent Meta targeting options that are disallowed for housing.
        Return JSON with keys: strategy, objective, audienceSuggestions, budgetRecommendation,
        durationRecommendation, headlines, primaryTexts, descriptions, creativeConcepts,
        imagePrompts, callsToAction, landingPageRecommendation, leadCaptureRecommendation,
        assumptions, policyNotes.
        Arrays should contain 3-5 strings where applicable.
        """;
    String userPrompt =
        """
        Property/project: %s
        Objective: %s
        Location: %s
        Budget: %s
        Duration: %s
        Segment: %s
        Goals: %s
        """
            .formatted(property, objective, location, budget, duration, segment, goals);

    Map<String, Object> proposal;
    boolean ai = false;
    var chat = openai.chatJson(system, userPrompt);
    if (chat.isPresent()) {
      proposal = mapper.readValue(chat.get().content(), Map.class);
      ai = true;
      usage.record(
          orgId,
          userId,
          "campaign_copilot",
          chat.get().model(),
          chat.get().promptTokens(),
          chat.get().completionTokens(),
          true,
          property);
    } else {
      proposal = fallbackCampaign(property, location, budget, duration);
      usage.record(orgId, userId, "campaign_copilot", "template", 0, 0, true, "fallback");
    }

    String proposalId = UUID.randomUUID().toString();
    try {
      jdbc.update(
          """
          INSERT INTO lo_campaign_proposals (id, org_id, status, input_json, proposal_json, created_by)
          VALUES (?, ?, 'draft', ?, ?, ?)
          """,
          proposalId,
          orgId,
          mapper.writeValueAsString(body),
          mapper.writeValueAsString(proposal),
          userId);
    } catch (Exception ignored) {
    }

    users.audit(orgId, userId, "ai.campaign_copilot", property);
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("proposalId", proposalId);
    out.put("proposal", proposal);
    out.put("openaiConfigured", openai.configured());
    out.put("source", ai ? "openai" : "template");
    out.put(
        "note",
        "AI proposals never publish campaigns. Customer approval is required before Meta publish.");
    return out;
  }

  @PostMapping("/api/v1/orgs/{orgId}/ai/sales-copilot")
  public Map<String, Object> salesCopilot(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) throws Exception {
    String userId = access.requireMembership(orgId);
    quotas.assertCanUseAi(orgId);
    String leadId = str(body.get("leadId"), "");
    Map<String, Object> leadCtx = new LinkedHashMap<>();
    if (!leadId.isBlank()) {
      leads
          .findLead(orgId, leadId)
          .ifPresent(
              lead -> {
                leadCtx.put("fullName", lead.fullName());
                leadCtx.put("email", lead.email());
                leadCtx.put("phone", lead.phone());
                leadCtx.put("source", lead.source());
                leadCtx.put("stage", lead.stage());
                leadCtx.put("notes", lead.notes());
              });
    }
    leadCtx.putAll(body);

    List<Map<String, Object>> propertySummaries = new ArrayList<>();
    for (var p : properties.list(orgId)) {
      propertySummaries.add(
          Map.of(
              "id", p.id(),
              "name", p.name(),
              "location", p.location() == null ? "" : p.location(),
              "priceLabel", p.priceLabel() == null ? "" : p.priceLabel()));
    }

    String system =
        """
        You are LeadOrbit Sales Copilot. Use ONLY provided lead and property data.
        Do not invent conversations, preferences, or intent not present in the input.
        Return JSON: summary, temperature (hot|warm|cold), qualificationSummary,
        nextBestActions (array), followUpMessage, matchingPropertyIds (array of ids from input),
        siteVisitPrep, explanation, openQuestions.
        """;
    String userPrompt =
        mapper.writeValueAsString(Map.of("lead", leadCtx, "properties", propertySummaries));

    Map<String, Object> advice;
    boolean ai = false;
    var chat = openai.chatJson(system, userPrompt);
    if (chat.isPresent()) {
      advice = mapper.readValue(chat.get().content(), Map.class);
      ai = true;
      usage.record(
          orgId,
          userId,
          "sales_copilot",
          chat.get().model(),
          chat.get().promptTokens(),
          chat.get().completionTokens(),
          true,
          leadId);
    } else {
      advice = fallbackSales(leadCtx);
      usage.record(orgId, userId, "sales_copilot", "template", 0, 0, true, "fallback");
    }
    users.audit(orgId, userId, "ai.sales_copilot", leadId);
    return Map.of(
        "advice",
        advice,
        "openaiConfigured",
        openai.configured(),
        "source",
        ai ? "openai" : "template",
        "note",
        "Agent must approve before sending any external message.");
  }

  @PostMapping("/api/v1/orgs/{orgId}/ai/marketing-analyst")
  public Map<String, Object> marketingAnalyst(
      @PathVariable String orgId, @RequestBody(required = false) Map<String, Object> body)
      throws Exception {
    String userId = access.requireMembership(orgId);
    quotas.assertCanUseAi(orgId);
    int leadCount = leads.listLeads(orgId).size();
    Integer campaignCountObj =
        jdbc.queryForObject(
            "SELECT COUNT(*) FROM lo_meta_launch_plans WHERE org_id = ?", Integer.class, orgId);
    int campaignCount = campaignCountObj == null ? 0 : campaignCountObj;

    Map<String, Object> facts = new LinkedHashMap<>();
    facts.put("leadsInCrm", leadCount);
    facts.put("localCampaignPlans", campaignCount);
    facts.put(
        "metaInsights",
        "unavailable — Meta Insights sync not configured; recommendations limited to CRM/local data");
    facts.put("input", body == null ? Map.of() : body);

    String system =
        """
        You are LeadOrbit Marketing Analyst. Only use provided facts.
        Never invent spend, impressions, CTR, or CPL.
        If Meta Insights are unavailable, say so and recommend what to measure next.
        Return JSON: summary, findings (array), recommendations (array),
        experiments (array), dataGaps (array), confidence (low|medium|high).
        """;
    Map<String, Object> report;
    boolean ai = false;
    var chat = openai.chatJson(system, mapper.writeValueAsString(facts));
    if (chat.isPresent()) {
      report = mapper.readValue(chat.get().content(), Map.class);
      ai = true;
      usage.record(
          orgId,
          userId,
          "marketing_analyst",
          chat.get().model(),
          chat.get().promptTokens(),
          chat.get().completionTokens(),
          true,
          null);
    } else {
      report =
          Map.of(
              "summary",
              "Local CRM shows "
                  + leadCount
                  + " leads and "
                  + campaignCount
                  + " launch plans. Meta Insights are not synced yet.",
              "findings",
              List.of("Meta performance metrics unavailable in this environment"),
              "recommendations",
              List.of("Connect Meta Insights sync before optimizing spend allocation"),
              "experiments",
              List.of("A/B two Creative Studio headlines on the next paused launch"),
              "dataGaps",
              List.of("impressions", "spend", "CPC", "CPL"),
              "confidence",
              "low");
      usage.record(orgId, userId, "marketing_analyst", "template", 0, 0, true, "fallback");
    }
    users.audit(orgId, userId, "ai.marketing_analyst", "leads=" + leadCount);
    return Map.of(
        "report",
        report,
        "facts",
        facts,
        "openaiConfigured",
        openai.configured(),
        "source",
        ai ? "openai" : "template");
  }

  @PostMapping("/api/v1/orgs/{orgId}/ai/images/generate")
  public Map<String, Object> generateImage(
      @PathVariable String orgId, @RequestBody Map<String, Object> body) throws Exception {
    String userId = access.requireMembership(orgId);
    quotas.assertCanUseAi(orgId);
    String prompt = str(body.get("prompt"), "");
    if (prompt.isBlank()) {
      throw new IllegalArgumentException("prompt is required");
    }
    var result = openai.generateImage(prompt, str(body.get("size"), "1024x1024"));
    if (result.isEmpty()) {
      usage.record(orgId, userId, "image_generate", openai.model(), 0, 0, false, "provider_failed");
      users.audit(orgId, userId, "ai.image_generate.failed", prompt);
      return Map.of(
          "ok",
          false,
          "openaiConfigured",
          openai.configured(),
          "error",
          openai.configured()
              ? "Image provider did not return a URL (check model access / billing)"
              : "OPENAI_API_KEY not configured — image generation unavailable");
    }
    usage.record(orgId, userId, "image_generate", openai.model(), 0, 0, true, prompt);
    users.audit(orgId, userId, "ai.image_generate", "ok");
    return Map.of(
        "ok",
        true,
        "url",
        result.get().url(),
        "revisedPrompt",
        result.get().revisedPrompt(),
        "openaiConfigured",
        true);
  }

  private static Map<String, Object> fallbackCampaign(
      String property, String location, String budget, String duration) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put(
        "strategy",
        "Launch a paused website OUTCOME_LEADS campaign for "
            + property
            + " focused on "
            + location
            + ", then review creatives in Ads Manager before activating.");
    m.put("objective", "OUTCOME_LEADS");
    m.put(
        "audienceSuggestions",
        List.of(
            "Use Advantage+ / broad eligible audiences — avoid restricted housing demographics",
            "Geo-focus around " + location,
            "Retarget landing page visitors after pixel is verified"));
    m.put("budgetRecommendation", budget);
    m.put("durationRecommendation", duration);
    m.put(
        "headlines",
        List.of(property + " in " + location, "Explore " + property, "Book a site visit"));
    m.put(
        "primaryTexts",
        List.of(
            "Discover "
                + property
                + " in "
                + location
                + ". Share your details to schedule a visit.",
            "Looking near "
                + location
                + "? See floor plans and pricing for "
                + property
                + "."));
    m.put("descriptions", List.of("Request details", "Schedule a visit"));
    m.put(
        "creativeConcepts",
        List.of("Exterior hero + amenities strip", "Floor-plan highlight", "Location connectivity"));
    m.put(
        "imagePrompts",
        List.of(
            "Photoreal exterior of modern residential project in "
                + location
                + ", daylight, no text overlay"));
    m.put("callsToAction", List.of("LEARN_MORE", "SIGN_UP"));
    m.put("landingPageRecommendation", "Property landing page with Instant Form or website lead form");
    m.put("leadCaptureRecommendation", "Website lead form with phone + consent; Instant Form optional");
    m.put("assumptions", List.of("Meta Insights not used in this template fallback"));
    m.put(
        "policyNotes",
        List.of("Housing Special Ad Category may apply — avoid discriminatory language/targeting"));
    return m;
  }

  private static Map<String, Object> fallbackSales(Map<String, Object> lead) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put(
        "summary",
        "Lead "
            + str(lead.get("fullName"), "unknown")
            + " from "
            + str(lead.get("source"), "unknown source")
            + " is in stage "
            + str(lead.get("stage"), "new")
            + ".");
    m.put("temperature", "warm");
    m.put("qualificationSummary", "Based only on stored fields — confirm budget and timeline on next call.");
    m.put(
        "nextBestActions",
        List.of("Call within business hours", "Confirm preferred location and BHK", "Offer site visit slots"));
    m.put(
        "followUpMessage",
        "Hi "
            + str(lead.get("fullName"), "there")
            + ", thanks for your interest. When works for a quick call to understand your requirements?");
    m.put("matchingPropertyIds", List.of());
    m.put("siteVisitPrep", List.of("Bring inventory sheet", "Confirm meeting point"));
    m.put("explanation", "Template advice — OpenAI not configured or unavailable");
    m.put("openQuestions", List.of("Budget?", "Possession timeline?", "Financing needed?"));
    return m;
  }

  private static String str(Object v, String fallback) {
    if (v == null) return fallback;
    String s = String.valueOf(v).trim();
    return s.isBlank() ? fallback : s;
  }
}
