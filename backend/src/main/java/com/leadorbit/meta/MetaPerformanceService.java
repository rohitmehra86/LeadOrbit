package com.leadorbit.meta;

import com.fasterxml.jackson.databind.JsonNode;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.MetaConnectionStore;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * How a published campaign is doing, in numbers a dealer understands: times shown, people
 * reached, clicks, leads and WhatsApp chats, money spent today and in total, budget left, and
 * whether the ad account can keep paying (prepaid balance, spend limit, failed payments).
 *
 * <p>Every part is read separately so one Meta error (e.g. no access to billing fields) doesn't
 * hide the rest. Money is returned in major units (rupees), not Meta's minor units.
 */
@Service
public class MetaPerformanceService {

  private static final Logger log = LoggerFactory.getLogger(MetaPerformanceService.class);

  static final String INSIGHT_FIELDS =
      "impressions,reach,frequency,spend,inline_link_clicks,inline_link_click_ctr,cpm,actions";
  static final String ADSET_FIELDS =
      "daily_budget,lifetime_budget,budget_remaining,start_time,end_time,effective_status,"
          + "learning_stage_info";
  static final String ACCOUNT_FIELDS =
      "currency,account_status,disable_reason,amount_spent,spend_cap,balance,is_prepay_account,"
          + "funding_source_details";

  /** Meta action types counted as leads (Instant forms and the lead page Pixel). */
  static final List<String> LEAD_ACTIONS =
      List.of("lead", "onsite_conversion.lead_grouped", "leadgen_grouped", "offsite_conversion.fb_pixel_lead");

  /** Meta action types counted as WhatsApp / Messenger chats started. */
  static final List<String> CHAT_ACTIONS =
      List.of(
          "onsite_conversion.messaging_conversation_started_7d",
          "onsite_conversion.total_messaging_connection");

  private final LeadStore leads;
  private final MetaConnectionStore connections;
  private final MetaGraphClient graph;

  public MetaPerformanceService(LeadStore leads, MetaConnectionStore connections, MetaGraphClient graph) {
    this.leads = leads;
    this.connections = connections;
    this.graph = graph;
  }

  public Map<String, Object> performance(String orgId, String metaCampaignId) {
    Map<String, Object> plan =
        leads
            .findLaunchPlan(orgId, metaCampaignId)
            .orElseThrow(() -> new IllegalArgumentException("Campaign not found in this organization"));
    int ourLeads = leads.countLeadsByCampaign(orgId).getOrDefault(metaCampaignId, 0);
    MetaConnectionStore.Connection conn;
    try {
      conn = connections.findSecrets(orgId).orElse(null);
    } catch (Exception e) {
      conn = null;
    }
    if (metaCampaignId.startsWith("demo_") || conn == null || MetaDemoSupport.isDemoToken(conn.accessToken())) {
      return demo(ourLeads, String.valueOf(plan.getOrDefault("currency", "INR")));
    }

    Map<String, Object> out = new LinkedHashMap<>();
    List<String> warnings = new ArrayList<>();
    out.put("demo", false);
    out.put("leads", ourLeads);
    String token = conn.accessToken();

    JsonNode life = insights(metaCampaignId, token, "maximum", false, warnings);
    out.put("totals", life == null ? null : stats(life.path("data").path(0)));
    JsonNode today = insights(metaCampaignId, token, "today", false, warnings);
    out.put("today", today == null ? null : stats(today.path("data").path(0)));
    JsonNode week = insights(metaCampaignId, token, "last_7d", true, warnings);
    List<Map<String, Object>> days = new ArrayList<>();
    if (week != null) {
      for (JsonNode d : week.path("data")) {
        Map<String, Object> s = stats(d);
        s.put("date", d.path("date_start").asText(""));
        days.add(s);
      }
    }
    out.put("days", days);
    out.put("platforms", platforms(metaCampaignId, token));
    out.put("designs", designs(metaCampaignId, token));

    String adsetId = plan.get("metaAdsetId") == null ? null : String.valueOf(plan.get("metaAdsetId"));
    if (adsetId != null && !adsetId.isBlank()) {
      try {
        out.put("budget", budget(graph.getObject(adsetId, token, ADSET_FIELDS)));
      } catch (Exception e) {
        log.debug("performance: adset {}: {}", adsetId, e.getMessage());
        warnings.add("Budget details couldn't be read from Meta right now.");
      }
    }
    if (conn.adAccountId() != null && !conn.adAccountId().isBlank()) {
      String act = conn.adAccountId().startsWith("act_") ? conn.adAccountId() : "act_" + conn.adAccountId();
      try {
        Map<String, Object> account = account(graph.getObject(act, token, ACCOUNT_FIELDS));
        account.put("billingUrl", billingUrl(act));
        out.put("account", account);
        out.put("currency", account.get("currency"));
      } catch (Exception e) {
        log.debug("performance: account {}: {}", act, e.getMessage());
        warnings.add("Ad account balance couldn't be read. Check billing in Meta if ads stop.");
      }
    }
    out.putIfAbsent("currency", plan.getOrDefault("currency", "INR"));
    out.put("live", life != null);
    out.put("warnings", warnings);
    return out;
  }

  private JsonNode insights(String campaignId, String token, String preset, boolean daily, List<String> warnings) {
    String edge = "insights.date_preset(" + preset + ")" + (daily ? ".time_increment(1)" : "");
    try {
      return graph.getObject(campaignId, token, edge + "{" + INSIGHT_FIELDS + "}").path("insights");
    } catch (Exception e) {
      log.debug("performance: insights {} {}: {}", campaignId, preset, e.getMessage());
      if (!warnings.contains(INSIGHTS_WARNING)) warnings.add(INSIGHTS_WARNING);
      return null;
    }
  }

  /** Results split by Facebook / Instagram (lifetime). Empty when Meta doesn't return a split. */
  private List<Map<String, Object>> platforms(String campaignId, String token) {
    try {
      JsonNode root =
          graph.getObject(
              campaignId,
              token,
              "insights.date_preset(maximum).breakdowns(publisher_platform){" + INSIGHT_FIELDS + "}");
      return platformRows(root.path("insights").path("data"));
    } catch (Exception e) {
      log.debug("performance: platform split {}: {}", campaignId, e.getMessage());
      return List.of();
    }
  }

  static List<Map<String, Object>> platformRows(JsonNode data) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (JsonNode row : data) {
      String platform = row.path("publisher_platform").asText("");
      if (platform.isBlank()) continue;
      Map<String, Object> s = stats(row);
      s.put("platform", platform.toLowerCase(Locale.ROOT));
      out.add(s);
    }
    return out;
  }

  /** Each ad (one per photo design) with its picture and results, so the dealer sees which design wins. */
  private List<Map<String, Object>> designs(String campaignId, String token) {
    try {
      JsonNode root =
          graph.getObject(
              campaignId,
              token,
              "ads.limit(10){id,name,effective_status,creative{image_url,thumbnail_url},"
                  + "insights.date_preset(maximum){" + INSIGHT_FIELDS + "}}");
      return designRows(root.path("ads").path("data"));
    } catch (Exception e) {
      log.debug("performance: designs {}: {}", campaignId, e.getMessage());
      return List.of();
    }
  }

  static List<Map<String, Object>> designRows(JsonNode ads) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (JsonNode ad : ads) {
      Map<String, Object> s = stats(ad.path("insights").path("data").path(0));
      s.put("adId", ad.path("id").asText(""));
      s.put("name", ad.path("name").asText(""));
      s.put("status", ad.path("effective_status").asText(""));
      String img = ad.path("creative").path("image_url").asText("");
      s.put("imageUrl", img.isBlank() ? ad.path("creative").path("thumbnail_url").asText("") : img);
      out.add(s);
    }
    return out;
  }

  static final String INSIGHTS_WARNING = "Results couldn't be read from Meta right now. Try Refresh.";

  /**
   * One insights row → plain numbers. Spend is Meta's insights {@code spend} only. A missing row or
   * a missing spend field stays null so the screen can show — instead of inventing ₹0 or a budget.
   */
  static Map<String, Object> stats(JsonNode row) {
    Map<String, Object> s = new LinkedHashMap<>();
    s.put("impressions", row.path("impressions").asLong(0));
    s.put("reach", row.path("reach").asLong(0));
    s.put("frequency", round2(row.path("frequency").asDouble(0)));
    s.put("spend", spendField(row));
    s.put("clicks", row.path("inline_link_clicks").asLong(0));
    s.put("ctr", round2(row.path("inline_link_click_ctr").asDouble(0)));
    s.put("cpm", round2(row.path("cpm").asDouble(0)));
    s.put("metaLeads", maxAction(row.path("actions"), LEAD_ACTIONS));
    s.put("chats", maxAction(row.path("actions"), CHAT_ACTIONS));
    return s;
  }

  /** Meta insights spend in rupees, or null when Meta did not return the field. */
  static Double spendField(JsonNode row) {
    if (row == null || row.isMissingNode() || !row.has("spend") || row.path("spend").isNull()) {
      return null;
    }
    double value = row.path("spend").asDouble(Double.NaN);
    return Double.isNaN(value) ? null : round2(value);
  }

  /** Meta reports the same lead under several action types, so take the largest, never the sum. */
  static long maxAction(JsonNode actions, List<String> types) {
    long best = 0;
    for (JsonNode a : actions) {
      if (types.contains(a.path("action_type").asText(""))) {
        best = Math.max(best, Math.round(a.path("value").asDouble(0)));
      }
    }
    return best;
  }

  static Map<String, Object> budget(JsonNode adset) {
    Map<String, Object> b = new LinkedHashMap<>();
    long lifetime = adset.path("lifetime_budget").asLong(0);
    long daily = adset.path("daily_budget").asLong(0);
    b.put("type", lifetime > 0 ? "lifetime" : "daily");
    b.put("amount", (lifetime > 0 ? lifetime : daily) / 100.0);
    // Daily budgets: what's left of today's budget. Lifetime: what's left overall.
    b.put("remaining", adset.has("budget_remaining") ? adset.path("budget_remaining").asLong(0) / 100.0 : null);
    b.put("startTime", isoOrNull(adset.path("start_time").asText("")));
    b.put("endTime", isoOrNull(adset.path("end_time").asText("")));
    b.put("deliveryStatus", adset.path("effective_status").asText(null));
    // LEARNING = Meta is still finding buyers; FAIL = "learning limited" (too few results).
    String learning = adset.path("learning_stage_info").path("status").asText("");
    b.put("learning", learning.isBlank() ? null : learning.toUpperCase(Locale.ROOT));
    return b;
  }

  /** Plain account state: can it keep paying for ads? */
  static Map<String, Object> account(JsonNode a) {
    Map<String, Object> m = new LinkedHashMap<>();
    int status = a.path("account_status").asInt(1);
    m.put("currency", a.path("currency").asText("INR"));
    m.put("status", accountStatus(status));
    m.put("statusText", accountStatusText(status));
    m.put("amountSpent", minor(a.path("amount_spent")));
    long cap = Math.round(minor(a.path("spend_cap")) * 100);
    m.put("spendCap", cap > 0 ? cap / 100.0 : null);
    m.put("spendCapLeft", cap > 0 ? Math.max(0, cap / 100.0 - minor(a.path("amount_spent"))) : null);
    m.put("balanceDue", minor(a.path("balance")));
    boolean prepaid = a.path("is_prepay_account").asBoolean(false);
    String funding = a.path("funding_source_details").path("display_string").asText("");
    m.put("prepaid", prepaid);
    m.put("funding", funding.isBlank() ? null : funding);
    m.put("hasPaymentMethod", !funding.isBlank());
    m.put("available", prepaidAvailable(funding));
    return m;
  }

  /** "ok", "payment" (unpaid / grace period), "review", "disabled" or "closed". */
  static String accountStatus(int code) {
    return switch (code) {
      case 1, 201 -> "ok";
      case 3, 8, 9 -> "payment";
      case 7 -> "review";
      case 2 -> "disabled";
      case 100, 101, 202 -> "closed";
      default -> "ok";
    };
  }

  static String accountStatusText(int code) {
    return switch (code) {
      case 1, 201 -> "Active";
      case 3 -> "Payment failed: ads have stopped until you pay the due amount";
      case 8 -> "Payment pending: Meta is settling your last bill";
      case 9 -> "Payment overdue: pay soon or ads will stop";
      case 7 -> "Meta is reviewing your ad account";
      case 2 -> "Ad account disabled by Meta";
      case 100, 101, 202 -> "Ad account closed";
      default -> "Active";
    };
  }

  private static final Pattern MONEY = Pattern.compile("([0-9][0-9,]*(?:\\.[0-9]+)?)");

  /** Prepaid funds from Meta's display string, e.g. "Available balance (₹1,234.50 INR)". */
  static Double prepaidAvailable(String display) {
    if (display == null || !display.toLowerCase(Locale.ROOT).contains("balance")) return null;
    Matcher m = MONEY.matcher(display);
    if (!m.find()) return null;
    try {
      return Double.parseDouble(m.group(1).replace(",", ""));
    } catch (NumberFormatException e) {
      return null;
    }
  }

  static String billingUrl(String act) {
    return "https://business.facebook.com/billing_hub/payment_settings/?asset_id=" + act.replaceFirst("^act_", "");
  }

  private static double minor(JsonNode n) {
    return n.isMissingNode() || n.isNull() ? 0 : round2(n.asDouble(0) / 100.0);
  }

  private static double round2(double v) {
    return Math.round(v * 100) / 100.0;
  }

  private static String isoOrNull(String metaTime) {
    if (metaTime == null || metaTime.isBlank()) return null;
    try {
      return MetaCampaignEditService.parseInstant(metaTime).toString();
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  /** Believable sample numbers for demo mode, so the panel can be tried without live ads. */
  private static Map<String, Object> demo(int ourLeads, String currency) {
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("demo", true);
    out.put("live", false);
    out.put("currency", currency);
    int leadsShown = Math.max(ourLeads, 14);
    out.put("leads", leadsShown);
    out.put("totals", demoStats(18_400, 9_200, 3_150.0, 236, 3, 0));
    out.put("today", demoStats(2_600, 1_900, 480.0, 31, 1, 0));
    List<Map<String, Object>> days = new ArrayList<>();
    LocalDate d = LocalDate.now().minusDays(7);
    long[][] rows = {{1900, 380, 22, 1}, {2400, 450, 30, 2}, {2700, 470, 35, 2}, {2500, 460, 33, 3}, {2900, 480, 40, 2}, {3000, 470, 41, 2}, {2400, 440, 35, 2}};
    for (long[] r : rows) {
      Map<String, Object> s = demoStats(r[0], r[0] * 6 / 10, r[1], r[2], r[3], 0);
      s.put("date", d.toString());
      days.add(s);
      d = d.plusDays(1);
    }
    out.put("days", days);
    Map<String, Object> fb = demoStats(11_000, 5_600, 1_900.0, 140, 8, 0);
    fb.put("platform", "facebook");
    Map<String, Object> ig = demoStats(7_400, 3_600, 1_250.0, 96, 6, 0);
    ig.put("platform", "instagram");
    out.put("platforms", List.of(fb, ig));
    List<Map<String, Object>> designs = new ArrayList<>();
    long[][] d3 = {{10_200, 1_800, 150, 10}, {5_400, 900, 60, 3}, {2_800, 450, 26, 1}};
    for (int i = 0; i < d3.length; i++) {
      Map<String, Object> s = demoStats(d3[i][0], d3[i][0] / 2, d3[i][1], d3[i][2], d3[i][3], 0);
      s.put("adId", "demo_ad_" + i);
      s.put("name", "Design " + (i + 1));
      s.put("status", "ACTIVE");
      s.put("imageUrl", "");
      designs.add(s);
    }
    out.put("designs", designs);
    Map<String, Object> budget = new LinkedHashMap<>();
    budget.put("type", "daily");
    budget.put("amount", 500.0);
    budget.put("remaining", 20.0);
    budget.put("startTime", java.time.Instant.now().minusSeconds(7 * 86_400).toString());
    budget.put("endTime", java.time.Instant.now().plusSeconds(10 * 86_400).toString());
    budget.put("deliveryStatus", "ACTIVE");
    budget.put("learning", "SUCCESS");
    out.put("budget", budget);
    Map<String, Object> account = new LinkedHashMap<>();
    account.put("currency", currency);
    account.put("status", "ok");
    account.put("statusText", "Active");
    account.put("amountSpent", 3_150.0);
    account.put("spendCap", null);
    account.put("spendCapLeft", null);
    account.put("balanceDue", 0.0);
    account.put("prepaid", true);
    account.put("funding", "Available balance (₹1,200.00 INR)");
    account.put("hasPaymentMethod", true);
    account.put("available", 1_200.0);
    account.put("billingUrl", null);
    out.put("account", account);
    out.put("warnings", List.of());
    return out;
  }

  private static Map<String, Object> demoStats(long impressions, long reach, double spend, long clicks, long leads, long chats) {
    Map<String, Object> s = new LinkedHashMap<>();
    s.put("impressions", impressions);
    s.put("reach", reach);
    s.put("frequency", reach > 0 ? round2((double) impressions / reach) : 0);
    s.put("spend", spend);
    s.put("clicks", clicks);
    s.put("ctr", impressions > 0 ? round2(clicks * 100.0 / impressions) : 0);
    s.put("cpm", impressions > 0 ? round2(spend * 1000 / impressions) : 0);
    s.put("metaLeads", leads);
    s.put("chats", chats);
    return s;
  }
}
