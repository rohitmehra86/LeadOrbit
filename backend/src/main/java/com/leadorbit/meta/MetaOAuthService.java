package com.leadorbit.meta;

import com.leadorbit.config.AppProperties;
import com.leadorbit.config.MetaProductionValidator;
import com.leadorbit.config.MetaProperties;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class MetaOAuthService {

  public static final List<String> REQUIRED_PERMISSIONS =
      List.of(
          "ads_management",
          "ads_read",
          "pages_show_list",
          "pages_read_engagement",
          "pages_manage_ads",
          "pages_manage_metadata",
          "business_management",
          "leads_retrieval",
          "instagram_basic");

  /** Needed to read a Page's linked Instagram account (and so to publish on Instagram). */
  public static final String INSTAGRAM_PERMISSION = "instagram_basic";

  /**
   * Explains why no Instagram account could be offered for a Page, or null when there is nothing
   * to explain. A missing {@code instagram_basic} grant wins over the raw Graph error: without it
   * Meta either errors or silently omits the linked account, and the fix is in the Login config.
   *
   * @param granted scopes from debug_token; empty when unknown
   * @param graphError the Graph lookup error, or null if the lookup succeeded
   */
  public static String instagramLookupProblem(java.util.Set<String> granted, String graphError) {
    if (granted != null && !granted.isEmpty() && !granted.contains(INSTAGRAM_PERMISSION)) {
      return "Meta login is missing the instagram_basic permission. Add instagram_basic (and the"
          + " Instagram accounts asset) to your Facebook Login for Business configuration, then"
          + " reconnect Meta and tick your Instagram account.";
    }
    return graphError;
  }

  /** Permissions required specifically for Page leadgen subscribed_apps. */
  public static final List<String> LEADGEN_SUBSCRIPTION_PERMISSIONS =
      List.of("pages_show_list", "pages_manage_metadata", "leads_retrieval");

  private final AppProperties appProperties;
  private final MetaProperties meta;
  private final MetaGraphClient graph;
  private final MetaProductionValidator metaGate;

  public MetaOAuthService(
      AppProperties appProperties,
      MetaProperties meta,
      MetaGraphClient graph,
      MetaProductionValidator metaGate) {
    this.appProperties = appProperties;
    this.meta = meta;
    this.graph = graph;
    this.metaGate = metaGate;
  }

  public String redirectUri() {
    if (meta.oauthRedirectUri() != null && !meta.oauthRedirectUri().isBlank()) {
      return meta.oauthRedirectUri().replaceAll("/$", "");
    }
    return appProperties.appUrl() + "/api/v1/meta/oauth/callback";
  }

  public List<String> setupHints() {
    List<String> hints = new ArrayList<>();
    if (metaGate.allowDemoConnect()) {
      hints.add(
          "Demo Meta mode is active (local/dev only). Connect works with sample assets; no live Facebook ads.");
      hints.add(
          "For real OAuth: set META_ADS_APP_ID, META_ADS_APP_SECRET, META_ADS_LOGIN_CONFIG_ID.");
    } else if (!metaGate.isLiveMetaReady()) {
      hints.add(
          "Live Meta Connect is disabled until META_ADS_APP_ID, META_ADS_APP_SECRET, META_ADS_LOGIN_CONFIG_ID, and TOKEN_ENCRYPTION_KEY are set on the server.");
    } else {
      hints.add("Create a Meta App (Business type) in developers.facebook.com");
      hints.add("Add Marketing API + Facebook Login for Business");
      hints.add("Set META_ADS_APP_ID, META_ADS_APP_SECRET, and META_ADS_LOGIN_CONFIG_ID");
    }
    hints.add("Customers Connect Meta (OAuth) per org — ads run on their ad account");
    hints.add("Website lead ads: select Pixel in Connect Meta");
    hints.add("Instant Form lead ads: select form in Connect Meta");
    hints.add("Add Valid OAuth Redirect URI in Meta App → Facebook Login → Settings");
    hints.add("Redirect URI: " + redirectUri());
    return hints;
  }

  public Map<String, Object> buildStartUrl(String state) {
    if (!meta.platformAppReady()) {
      return Map.of(
          "status",
          "pending_configuration",
          "detail",
          "META_ADS_APP_ID and META_ADS_APP_SECRET required",
          "url",
          "",
          "setupHints",
          setupHints());
    }
    if (!meta.loginConfigReady()) {
      return Map.of(
          "status",
          "pending_configuration",
          "detail",
          "META_ADS_LOGIN_CONFIG_ID missing or invalid",
          "url",
          "",
          "setupHints",
          setupHints());
    }
    String redirect = redirectUri();
    if (!redirect.startsWith("https://") && !redirect.startsWith("http://127.0.0.1")
        && !redirect.startsWith("http://localhost")) {
      return Map.of(
          "status",
          "pending_configuration",
          "detail",
          "META_ADS_OAUTH_REDIRECT_URI must be https (or localhost for development)",
          "url",
          "",
          "setupHints",
          setupHints());
    }
    // Facebook Login for Business: use config_id (not scope). response_type=code with
    // override_default_response_type=true matches Meta's documented manual login flow.
    // Do not put App ID in place of a customer Facebook user id — that is resolved via /me later.
    String url =
        "https://www.facebook.com/"
            + meta.graphVersion()
            + "/dialog/oauth"
            + "?client_id="
            + enc(meta.appId())
            + "&redirect_uri="
            + enc(redirect)
            + "&state="
            + enc(state)
            + "&response_type=code"
            + "&override_default_response_type=true"
            + "&config_id="
            + enc(meta.loginConfigId());
    return Map.of(
        "status",
        "ready",
        "detail",
        "Facebook Login for Business OAuth start URL ready",
        "url",
        url,
        "redirectUri",
        redirect,
        "configId",
        meta.loginConfigId(),
        "setupHints",
        setupHints());
  }

  public MetaGraphClient.TokenExchange exchangeCode(String code) {
    return graph.exchangeCode(meta.appId(), meta.appSecret(), redirectUri(), code);
  }

  public MetaGraphClient.TokenExchange exchangeLongLived(String shortLived) {
    return graph.exchangeLongLived(meta.appId(), meta.appSecret(), shortLived);
  }

  private static String enc(String value) {
    return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8);
  }
}
