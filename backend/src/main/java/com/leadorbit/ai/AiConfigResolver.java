package com.leadorbit.ai;

import com.leadorbit.store.AiCredentialStore;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Resolves effective AI credentials: personal BYOK → org BYOK.
 *
 * <p>Platform / LeadOrbit-managed credentials are used only when {@code
 * leadorbit.managed-ai.enabled=true} (entitlement). Never silently switch customers to platform
 * inference.
 */
@Service
public class AiConfigResolver {

  public record ResolvedAi(String provider, String apiKey, String source, String credentialId) {}

  private final AiCredentialStore credentials;
  private final OpenAiClient platformOpenAi;
  private final boolean managedAiEnabled;

  public AiConfigResolver(
      AiCredentialStore credentials,
      OpenAiClient platformOpenAi,
      @Value("${leadorbit.managed-ai.enabled:false}") boolean managedAiEnabled) {
    this.credentials = credentials;
    this.platformOpenAi = platformOpenAi;
    this.managedAiEnabled = managedAiEnabled;
  }

  public Optional<ResolvedAi> resolve(String orgId, String userId, String preferredProvider) {
    boolean explicit = preferredProvider != null && !preferredProvider.isBlank();
    // Explicit provider: no silent switch to another vendor. Blank: discover any BYOK.
    String[] providers =
        explicit
            ? new String[] {preferredProvider.trim().toLowerCase()}
            : new String[] {"openai", "openrouter", "anthropic", "google"};

    for (String provider : providers) {
      Optional<AiCredentialStore.ResolvedKey> key =
          credentials.resolveKeyWithScope(orgId, userId, provider);
      if (key.isPresent() && !key.get().apiKey().isBlank()) {
        return Optional.of(
            new ResolvedAi(
                provider, key.get().apiKey(), key.get().scope(), key.get().credentialId()));
      }
    }

    if (managedAiEnabled && platformOpenAi.configured()) {
      return Optional.of(new ResolvedAi("openai", "__platform__", "managed", null));
    }
    return Optional.empty();
  }

  public boolean hasAnyConfiguration(String orgId, String userId) {
    // Discovery across BYOK providers — blank preferred means "any configured".
    return resolve(orgId, userId, null).isPresent();
  }

  public boolean managedAiEnabled() {
    return managedAiEnabled;
  }
}
