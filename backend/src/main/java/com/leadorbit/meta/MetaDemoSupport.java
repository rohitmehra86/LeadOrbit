package com.leadorbit.meta;

import java.util.List;
import java.util.Map;

/** Local / staging UI path when Meta app credentials are not configured. */
public final class MetaDemoSupport {

  public static final String TOKEN_PREFIX = "demo:v1:";
  public static final String DEMO_TOKEN = TOKEN_PREFIX + "local";

  public static final String AD_ACCOUNT_ID = "act_100000000000001";
  public static final String PAGE_ID = "100000000000001";
  public static final String PIXEL_ID = "200000000000001";
  public static final String LEAD_FORM_ID = "300000000000001";

  private MetaDemoSupport() {}

  public static boolean isDemoToken(String token) {
    return token != null && token.startsWith(TOKEN_PREFIX);
  }

  public static List<MetaGraphClient.NamedId> adAccounts() {
    return List.of(
        new MetaGraphClient.NamedId(AD_ACCOUNT_ID, "LeadOrbit Demo Ad Account"),
        new MetaGraphClient.NamedId("act_100000000000002", "LeadOrbit Demo Ad Account 2"));
  }

  public static List<MetaGraphClient.PageOption> pages() {
    return List.of(
        new MetaGraphClient.PageOption(PAGE_ID, "LeadOrbit Demo Page", DEMO_TOKEN),
        new MetaGraphClient.PageOption("100000000000002", "LeadOrbit Demo Page 2", DEMO_TOKEN));
  }

  public static List<MetaGraphClient.NamedId> pixels() {
    return List.of(
        new MetaGraphClient.NamedId(PIXEL_ID, "LeadOrbit Demo Pixel"),
        new MetaGraphClient.NamedId("200000000000002", "LeadOrbit Demo Pixel 2"));
  }

  public static List<MetaGraphClient.NamedId> leadForms() {
    return List.of(
        new MetaGraphClient.NamedId(LEAD_FORM_ID, "LeadOrbit Demo Instant Form"),
        new MetaGraphClient.NamedId("300000000000002", "LeadOrbit Demo Instant Form 2"));
  }

  public static Map<String, Object> sampleInsightRow() {
    return Map.of(
        "campaignId",
        "demo_campaign_1",
        "campaignName",
        "Demo Leads Campaign",
        "spend",
        "1250.00",
        "impressions",
        "42000",
        "clicks",
        "980",
        "ctr",
        "2.33",
        "cpc",
        "1.28",
        "leads",
        "37",
        "cpl",
        "33.78",
        "source",
        "meta_demo");
  }
}
