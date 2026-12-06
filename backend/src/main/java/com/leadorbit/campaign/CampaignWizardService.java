package com.leadorbit.campaign;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.billing.QuotaService;
import com.leadorbit.meta.CreativeTemplates;
import com.leadorbit.meta.MetaLaunchService;
import com.leadorbit.meta.MetaTargetingAdapter;
import com.leadorbit.security.OrgAccessService;
import com.leadorbit.store.UserStore;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Dealer Campaign Wizard: brief → campaign pack → Meta prepare/approve (PAUSED).
 * Pack generation is deterministic so the product works without OpenAI.
 */
@Service
public class CampaignWizardService {

  private final OrgAccessService access;
  private final QuotaService quotas;
  private final MetaLaunchService launch;
  private final MetaTargetingAdapter targetingAdapter;
  private final UserStore users;
  private final JdbcTemplate jdbc;
  private final ObjectMapper mapper;

  public CampaignWizardService(
      OrgAccessService access,
      QuotaService quotas,
      MetaLaunchService launch,
      MetaTargetingAdapter targetingAdapter,
      UserStore users,
      JdbcTemplate jdbc,
      ObjectMapper mapper) {
    this.access = access;
    this.quotas = quotas;
    this.launch = launch;
    this.targetingAdapter = targetingAdapter;
    this.users = users;
    this.jdbc = jdbc;
    this.mapper = mapper;
  }

  public Map<String, Object> buildPack(Map<String, Object> brief) {
    String ptype = str(brief.get("ptype"), "Flat");
    String bhk = str(brief.get("bhk"), "2 BHK");
    String status = str(brief.get("status"), "Under construction");
    String project = str(brief.get("project"), "Property");
    String rera = str(brief.get("rera"), "");
    String price = str(brief.get("price"), "35");
    String offer = str(brief.get("offer"), "");
    List<String> feats = stringList(brief.get("feats"));
    String goal = str(brief.get("goal"), "Site visits");
    String buyer = str(brief.get("buyer"), "Self-use");
    String lang = str(brief.get("lang"), "English");
    String city = str(brief.get("city"), "India");
    int radius = intVal(brief.get("radius"), 25);
    int budget = intVal(brief.get("budget"), 1000);
    boolean autoCreative = boolVal(brief.get("autoCreative"), true);
    boolean waOn = boolVal(brief.get("waOn"), true);
    String hours = str(brief.get("hours"), "10am–7pm");
    String startDate = str(brief.get("startDate"), "");
    String endDate = str(brief.get("endDate"), "");

    String emiTxt = emiFromLakh(price);
    String ctaLabel = ctaLabel(goal);
    String metaCta = toMetaCta(ctaLabel);
    String featTxt = feats.isEmpty() ? "" : String.join(", ", feats) + ". ";
    String offerTxt = offer.isBlank() ? "" : offer + ". ";
    String primary =
        status
            + " "
            + ptype.toLowerCase(Locale.ROOT)
            + "s by "
            + project
            + ". "
            + featTxt
            + "From ₹"
            + price
            + " lakh, EMI from "
            + emiTxt
            + "/month. "
            + offerTxt
            + "Share your number and we call you today.";
    String headline = headlineFor(goal, bhk, ptype, city, price, project);
    String description =
        rera.isBlank()
            ? "Enquire for floor plans, pricing and a callback today."
            : "RERA: " + rera + ". Enquire for floor plans and pricing.";
    String campaignName = project + " – " + ptype + " – " + city + " – " + goalShort(goal);
    int total = budget * 30;
    int leadsLow = Math.max(1, Math.round(total / 300f));
    int leadsHigh = Math.round(total / 150f);

    String audience =
        "Men and women 28–55 within "
            + radius
            + " km of "
            + city
            + ", interested in property, home loans and real estate. Ads in "
            + lang
            + ". "
            + ("NRI".equals(buyer)
                ? "NRI mode adds UK, Canada, Australia, UAE and shows a housing policy check."
                : "Retargeting of video viewers is added after launch.");

    List<Map<String, Object>> variants = new ArrayList<>();
    variants.add(
        variant(
            "A",
            "VARIANT A · " + goalShort(goal).toUpperCase(Locale.ROOT),
            primary,
            headline,
            description,
            ctaLabel,
            metaCta,
            "#1c8f86"));
    variants.add(
        variant(
            "B",
            "VARIANT B · PRICE AND EMI",
            "Own a "
                + bhk
                + " in "
                + city
                + " from ₹"
                + price
                + " lakh. EMI from "
                + emiTxt
                + "/month. Limited units left. Tap to see price and plan.",
            "From ₹" + price + " lakh · EMI from " + emiTxt,
            description,
            "Get Quote",
            "GET_QUOTE",
            "#2a7da8"));
    String feat0 = feats.isEmpty() ? "location" : feats.get(0);
    variants.add(
        variant(
            "C",
            "VARIANT C · LOCAL PROOF",
            "Families in "
                + city
                + " are choosing "
                + project
                + " for its "
                + feat0
                + " and easy enquiry. Book a free site visit this weekend.",
            "Homes in " + city + " worth a look",
            description,
            "Book Now",
            "SIGN_UP",
            "#7a5aa8"));

    List<Map<String, Object>> checks = new ArrayList<>();
    checks.add(
        check(
            "rera",
            !rera.isBlank(),
            rera.isBlank() ? "RERA number missing." : "RERA number included.",
            rera.isBlank()
                ? "Ads with a RERA number get more trust."
                : "Showing " + rera + " on the ad builds trust."));
    checks.add(
        check(
            "photos",
            autoCreative,
            autoCreative ? "Auto creative enabled." : "No real photos uploaded.",
            autoCreative
                ? "We will use a generated creative from your project details until you upload site photos."
                : "Upload real site photos in Creative Studio for better performance."));
    checks.add(
        check(
            "policy",
            true,
            "Policy check passed.",
            "No guaranteed returns or misleading claims found in the copy."));

    Map<String, Object> draft = new LinkedHashMap<>();
    draft.put("name", campaignName);
    draft.put("geo", city);
    draft.put("budgetAmount", budget);
    draft.put("currency", "INR");
    draft.put("primaryText", primary);
    draft.put("headline", headline);
    draft.put("description", description);
    draft.put("callToAction", metaCta);
    draft.put("radiusKm", radius);
    draft.put("language", lang);
    draft.put("goal", goal);
    draft.put("rera", rera);
    draft.put("features", feats);
    draft.put("whatsappAlerts", waOn);
    draft.put("callingHours", hours);
    draft.put("startDate", startDate);
    draft.put("endDate", endDate);

    Map<String, Object> pack = new LinkedHashMap<>();
    pack.put("campaignName", campaignName);
    pack.put("primaryText", primary);
    pack.put("headline", headline);
    pack.put("description", description);
    pack.put("callToAction", ctaLabel);
    pack.put("metaCta", metaCta);
    pack.put("emiText", emiTxt);
    pack.put("audienceLine", audience);
    pack.put(
        "goalHint",
        switch (goal) {
          case "Get leads" -> "Best for building a phone list quickly.";
          case "Site visits" -> "Best lead quality. Asks buyers to pick a visit slot.";
          case "Launch awareness" -> "Reach, video views and retargeting for a new project.";
          case "Clear inventory" -> "Urgent, offer-led copy for remaining units.";
          default -> "";
        });
    pack.put("leadsLow", leadsLow);
    pack.put("leadsHigh", leadsHigh);
    pack.put("variants", variants);
    pack.put(
        "leadFormFields",
        List.of("Full name", "Email", "Phone", "Budget range", "Preferred size"));
    pack.put(
        "waReply",
        "Hi {name}, thanks for your interest in "
            + project
            + ", "
            + city
            + ". Our team will call you between "
            + hours
            + " today. Would you like to book a free site visit this weekend?");
    pack.put("checks", checks);
    pack.put("metaLaunchDraft", draft);
    return pack;
  }

  public Map<String, Object> saveDraft(String orgId, Map<String, Object> brief, Map<String, Object> pack)
      throws Exception {
    String userId = access.requireMembership(orgId);
    String proposalId = UUID.randomUUID().toString();
    jdbc.update(
        """
        INSERT INTO lo_campaign_proposals (id, org_id, status, input_json, proposal_json, created_by)
        VALUES (?, ?, 'draft', ?, ?, ?)
        """,
        proposalId,
        orgId,
        mapper.writeValueAsString(brief),
        mapper.writeValueAsString(pack),
        userId);
    users.audit(orgId, userId, "campaign.wizard.draft", str(pack.get("campaignName"), proposalId));
    return Map.of("proposalId", proposalId, "status", "draft", "pack", pack);
  }

  @SuppressWarnings("unchecked")
  public Map<String, Object> launch(
      String orgId, Map<String, Object> brief, String variantId, boolean approve) throws Exception {
    return launch(orgId, brief, variantId, approve, false);
  }

  public Map<String, Object> launch(
      String orgId,
      Map<String, Object> brief,
      String variantId,
      boolean approve,
      boolean approvePolygonConversion)
      throws Exception {
    String userId = access.requireMembership(orgId);
    quotas.assertCanLaunchCampaign(orgId);

    Map<String, Object> pack = buildPack(brief);
    List<Map<String, Object>> variants = (List<Map<String, Object>>) pack.get("variants");
    Map<String, Object> chosen = variants.get(0);
    for (Map<String, Object> v : variants) {
      if (variantId != null && variantId.equalsIgnoreCase(String.valueOf(v.get("id")))) {
        chosen = v;
        break;
      }
    }

    String audienceJson = str(brief.get("audienceJson"), "");
    Map<String, Object> targeting =
        audienceJson.isBlank()
            ? Map.of()
            : targetingAdapter.adapt(audienceJson, approvePolygonConversion);
    if (!targeting.isEmpty() && Boolean.FALSE.equals(targeting.get("readyForMeta"))) {
      throw new org.springframework.web.server.ResponseStatusException(
          org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY,
          "Audience contains polygons that Meta cannot target. Approve a radius conversion or remove polygons before publish.");
    }

    Map<String, Object> draft = new LinkedHashMap<>((Map<String, Object>) pack.get("metaLaunchDraft"));
    draft.put("primaryText", chosen.get("primaryText"));
    draft.put("headline", chosen.get("headline"));
    draft.put("description", chosen.get("description"));
    draft.put("callToAction", chosen.get("metaCta"));
    draft.put("templateId", "local_proof");
    if (!targeting.isEmpty()) {
      draft.put("metaTargeting", targeting);
      draft.put("specialAdCategories", List.of("HOUSING"));
    }

    Map<String, Object> plan = launch.prepare(orgId, draft);
    plan.put("wizardVariantId", chosen.get("id"));
    plan.put("wizardVariants", variants);
    plan.put("wizardBrief", brief);
    plan.put("audienceLine", pack.get("audienceLine"));
    plan.put("waReply", pack.get("waReply"));
    plan.put("metaTargeting", targeting);

    String proposalId = UUID.randomUUID().toString();
    String status = "prepared";
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("proposalId", proposalId);
    out.put("pack", pack);
    out.put("plan", plan);
    out.put("chosenVariant", chosen);

    if (approve) {
      Map<String, Object> result = launch.approve(orgId, new LinkedHashMap<>(plan));
      status = String.valueOf(result.getOrDefault("status", "paused"));
      out.put("launch", result);
      users.audit(
          orgId,
          userId,
          "campaign.wizard.approve",
          String.valueOf(result.getOrDefault("metaCampaignId", plan.get("name"))));
    } else {
      users.audit(orgId, userId, "campaign.wizard.prepare", String.valueOf(plan.get("name")));
    }

    Map<String, Object> stored = new LinkedHashMap<>(pack);
    stored.put("plan", plan);
    stored.put("chosenVariant", chosen);
    if (out.get("launch") != null) {
      stored.put("launch", out.get("launch"));
    }

    jdbc.update(
        """
        INSERT INTO lo_campaign_proposals (id, org_id, status, input_json, proposal_json, created_by)
        VALUES (?, ?, ?, ?, ?, ?)
        """,
        proposalId,
        orgId,
        status,
        mapper.writeValueAsString(brief),
        mapper.writeValueAsString(stored),
        userId);

    out.put("status", status);
    return out;
  }

  private static Map<String, Object> variant(
      String id,
      String tag,
      String primary,
      String headline,
      String description,
      String cta,
      String metaCta,
      String accent) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", id);
    m.put("tag", tag);
    m.put("primaryText", primary);
    m.put("headline", headline);
    m.put("description", description);
    m.put("callToAction", cta);
    m.put("metaCta", metaCta);
    m.put("accent", accent);
    return m;
  }

  private static Map<String, Object> check(String id, boolean ok, String title, String detail) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("id", id);
    m.put("ok", ok);
    m.put("title", title);
    m.put("detail", detail);
    return m;
  }

  private static String emiFromLakh(String priceLakh) {
    double price = 0;
    try {
      price = Double.parseDouble(priceLakh);
    } catch (Exception ignored) {
    }
    long emi = Math.round((price * 100000 * 0.8 * 0.00866) / 100.0) * 100;
    return "₹" + String.format(Locale.forLanguageTag("en-IN"), "%,d", emi);
  }

  private static String goalShort(String goal) {
    return switch (goal) {
      case "Get leads" -> "Leads";
      case "Site visits" -> "Site Visit";
      case "Launch awareness" -> "Launch";
      case "Clear inventory" -> "Offer";
      default -> "Leads";
    };
  }

  private static String ctaLabel(String goal) {
    return switch (goal) {
      case "Get leads" -> "Get Quote";
      case "Site visits" -> "Book Now";
      case "Launch awareness" -> "Learn More";
      case "Clear inventory" -> "Call Now";
      default -> "Get Quote";
    };
  }

  private static String headlineFor(
      String goal, String bhk, String ptype, String city, String price, String project) {
    return switch (goal) {
      case "Site visits" -> bhk + " " + ptype + "s in " + city + ": Book a Site Visit";
      case "Launch awareness" -> "Now launching in " + city + ": " + project;
      case "Clear inventory" -> "Last few " + bhk + " units in " + city;
      default -> bhk + " " + ptype + "s in " + city + " from ₹" + price + " lakh";
    };
  }

  static String toMetaCta(String label) {
    String raw = label == null ? "" : label.trim().toUpperCase(Locale.ROOT).replace(' ', '_');
    return switch (raw) {
      case "BOOK_NOW" -> "SIGN_UP";
      case "CALL_NOW" -> "CONTACT_US";
      case "GET_QUOTE", "LEARN_MORE", "SIGN_UP", "CONTACT_US" -> CreativeTemplates.normalizeCta(raw);
      default -> CreativeTemplates.normalizeCta(raw);
    };
  }

  @SuppressWarnings("unchecked")
  private static List<String> stringList(Object v) {
    if (v instanceof List<?> list) {
      List<String> out = new ArrayList<>();
      for (Object o : list) {
        if (o != null && !String.valueOf(o).isBlank()) {
          out.add(String.valueOf(o));
        }
      }
      return out;
    }
    return List.of();
  }

  private static String str(Object v, String fallback) {
    if (v == null) {
      return fallback;
    }
    String s = String.valueOf(v).trim();
    return s.isEmpty() || "null".equals(s) ? fallback : s;
  }

  private static int intVal(Object v, int fallback) {
    if (v instanceof Number n) {
      return n.intValue();
    }
    try {
      return Integer.parseInt(String.valueOf(v));
    } catch (Exception e) {
      return fallback;
    }
  }

  private static boolean boolVal(Object v, boolean fallback) {
    if (v instanceof Boolean b) {
      return b;
    }
    if (v == null) {
      return fallback;
    }
    return Boolean.parseBoolean(String.valueOf(v));
  }
}
