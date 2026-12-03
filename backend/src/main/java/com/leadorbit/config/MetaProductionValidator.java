package com.leadorbit.config;

import com.leadorbit.security.TokenCrypto;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Validates Meta platform configuration on production-like profiles.
 *
 * <p>Does <strong>not</strong> crash the whole process when Meta App credentials are still being
 * set up (that previously caused Render 503). Instead Meta Connect stays disabled until config is
 * complete. Set {@code META_FAIL_ON_INVALID_CONFIG=true} to restore hard-fail for CI/gated deploys.
 */
@Component
public class MetaProductionValidator implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(MetaProductionValidator.class);

  private final Environment env;
  private final MetaProperties meta;
  private final TokenCrypto crypto;
  private final AtomicBoolean productionMetaReady = new AtomicBoolean(false);
  private final AtomicBoolean productionProfile = new AtomicBoolean(false);

  public MetaProductionValidator(Environment env, MetaProperties meta, TokenCrypto crypto) {
    this.env = env;
    this.meta = meta;
    this.crypto = crypto;
  }

  public boolean isProductionProfile() {
    return productionProfile.get() || detectProduction();
  }

  /** True when live customer Meta OAuth is safe to offer. */
  public boolean isLiveMetaReady() {
    if (!isProductionProfile()) {
      return meta.platformAppReady() && meta.loginConfigReady();
    }
    return productionMetaReady.get();
  }

  /** Demo connect never runs on production-like profiles. */
  public boolean allowDemoConnect() {
    return !isProductionProfile() && meta.demoConnectEnabled();
  }

  @Override
  public void run(ApplicationArguments args) {
    boolean prod = detectProduction();
    productionProfile.set(prod);

    if (!prod) {
      if (meta.demoConnectEnabled()) {
        log.warn("Meta demo connect is enabled (local/dev only). Not for customer production.");
      }
      productionMetaReady.set(meta.platformAppReady() && meta.loginConfigReady());
      return;
    }

    List<String> errors = new ArrayList<>();
    if (meta.demoMode()) {
      errors.add("META_ADS_DEMO_MODE must be false in production");
    }
    if (meta.allowEnvFallback()) {
      errors.add("META_ADS_ALLOW_ENV_FALLBACK must be false in production");
    }
    if (!meta.platformAppReady()) {
      errors.add("META_ADS_APP_ID and META_ADS_APP_SECRET are required for live Meta Connect");
    }
    if (!meta.loginConfigReady()) {
      errors.add("META_ADS_LOGIN_CONFIG_ID is required for live Meta Connect");
    }
    if (!crypto.isConfigured()) {
      errors.add("TOKEN_ENCRYPTION_KEY is required in production (do not use JWT secret fallback)");
    }

    if (!errors.isEmpty()) {
      productionMetaReady.set(false);
      String detail = String.join("; ", errors);
      log.error(
          "Meta production configuration incomplete — site will stay up but Meta Connect is disabled until fixed: {}",
          detail);
      boolean hardFail =
          Boolean.parseBoolean(env.getProperty("META_FAIL_ON_INVALID_CONFIG", "false"))
              || Boolean.parseBoolean(
                  env.getProperty("leadorbit.meta.fail-on-invalid-production-config", "false"));
      if (hardFail) {
        throw new IllegalStateException(
            "LeadOrbit Meta production configuration invalid: " + detail);
      }
      return;
    }

    productionMetaReady.set(true);
    log.info(
        "Meta production config OK (platform app ready, encryption on, demo/fallback off, graph={})",
        meta.graphVersion());
  }

  private boolean detectProduction() {
    return Arrays.stream(env.getActiveProfiles())
        .anyMatch(
            p ->
                p.equalsIgnoreCase("supabase")
                    || p.equalsIgnoreCase("prod")
                    || p.equalsIgnoreCase("production"));
  }
}
