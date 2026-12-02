package com.leadorbit.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "leadorbit.meta")
public record MetaProperties(
    String appId,
    String appSecret,
    String loginConfigId,
    String oauthRedirectUri,
    String webhookVerifyToken,
    boolean allowEnvFallback,
    boolean demoMode,
    String graphApiVersion,
    String accessToken,
    String adAccountId,
    String pageId,
    String pixelId,
    String leadGenFormId) {

  public boolean platformAppReady() {
    return notBlank(appId) && notBlank(appSecret);
  }

  public boolean loginConfigReady() {
    return notBlank(loginConfigId) && loginConfigId.matches("\\d{5,32}");
  }

  /** Demo connect only when explicitly enabled and platform app is not configured. */
  public boolean demoConnectEnabled() {
    return demoMode && !platformAppReady();
  }

  public boolean allowEnvFallback() {
    return allowEnvFallback;
  }

  public String graphVersion() {
    if (graphApiVersion == null || graphApiVersion.isBlank()) {
      return "v21.0";
    }
    String v = graphApiVersion.trim();
    return v.startsWith("v") ? v : "v" + v;
  }

  private static boolean notBlank(String value) {
    return value != null && !value.isBlank();
  }
}
