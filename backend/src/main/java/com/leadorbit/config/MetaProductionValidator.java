package com.leadorbit.config;

import com.leadorbit.security.TokenCrypto;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Fails fast in production-like profiles when Meta platform credentials or token encryption are
 * missing, and refuses demo / env-fallback modes outside isolated local/demo environments.
 */
@Component
public class MetaProductionValidator implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(MetaProductionValidator.class);

  private final Environment env;
  private final MetaProperties meta;
  private final TokenCrypto crypto;

  public MetaProductionValidator(Environment env, MetaProperties meta, TokenCrypto crypto) {
    this.env = env;
    this.meta = meta;
    this.crypto = crypto;
  }

  @Override
  public void run(ApplicationArguments args) {
    if (!isProductionLike()) {
      if (meta.demoConnectEnabled()) {
        log.warn("Meta demo connect is enabled (local/dev only). Not for customer production.");
      }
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
      errors.add("META_ADS_APP_ID and META_ADS_APP_SECRET are required in production");
    }
    if (!meta.loginConfigReady()) {
      errors.add("META_ADS_LOGIN_CONFIG_ID is required in production");
    }
    if (!crypto.isConfigured()) {
      errors.add("TOKEN_ENCRYPTION_KEY is required in production (do not use JWT secret fallback)");
    }
    if (!errors.isEmpty()) {
      throw new IllegalStateException(
          "LeadOrbit Meta production configuration invalid: " + String.join("; ", errors));
    }
    log.info(
        "Meta production config OK (platform app ready, encryption on, demo/fallback off, graph={})",
        meta.graphVersion());
  }

  private boolean isProductionLike() {
    return Arrays.stream(env.getActiveProfiles())
        .anyMatch(p -> p.equalsIgnoreCase("supabase") || p.equalsIgnoreCase("prod") || p.equalsIgnoreCase("production"));
  }
}
