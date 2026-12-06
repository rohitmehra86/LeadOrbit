package com.leadorbit.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.leadorbit.store.AiCredentialStore;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AiConfigResolverTest {

  @Test
  void doesNotUsePlatformKeyWhenManagedAiDisabled() {
    AiCredentialStore store = mock(AiCredentialStore.class);
    OpenAiClient platform = mock(OpenAiClient.class);
    when(platform.configured()).thenReturn(true);
    when(store.resolveKeyWithScope(any(), any(), any())).thenReturn(Optional.empty());

    AiConfigResolver resolver = new AiConfigResolver(store, platform, false);
    assertTrue(resolver.resolve("org", "user", "openai").isEmpty());
  }

  @Test
  void usesManagedPlatformWhenEntitled() {
    AiCredentialStore store = mock(AiCredentialStore.class);
    OpenAiClient platform = mock(OpenAiClient.class);
    when(platform.configured()).thenReturn(true);
    when(store.resolveKeyWithScope(any(), any(), any())).thenReturn(Optional.empty());

    AiConfigResolver resolver = new AiConfigResolver(store, platform, true);
    var resolved = resolver.resolve("org", "user", "openai");
    assertTrue(resolved.isPresent());
    assertEquals("managed", resolved.get().source());
  }

  @Test
  void prefersPersonalByok() {
    AiCredentialStore store = mock(AiCredentialStore.class);
    OpenAiClient platform = mock(OpenAiClient.class);
    when(store.resolveKeyWithScope("org", "user", "openai"))
        .thenReturn(
            Optional.of(
                new AiCredentialStore.ResolvedKey("sk-test", "personal", "cred1", "gpt-4o-mini")));

    AiConfigResolver resolver = new AiConfigResolver(store, platform, false);
    var resolved = resolver.resolve("org", "user", "openai");
    assertTrue(resolved.isPresent());
    assertEquals("personal", resolved.get().source());
    assertEquals("sk-test", resolved.get().apiKey());
  }

  @Test
  void doesNotSilentlyFallBackToAnotherProvider() {
    AiCredentialStore store = mock(AiCredentialStore.class);
    OpenAiClient platform = mock(OpenAiClient.class);
    when(store.resolveKeyWithScope("org", "user", "anthropic")).thenReturn(Optional.empty());
    when(store.resolveKeyWithScope("org", "user", "openai"))
        .thenReturn(
            Optional.of(
                new AiCredentialStore.ResolvedKey("sk-openai", "organization", "c2", "gpt-4o-mini")));

    AiConfigResolver resolver = new AiConfigResolver(store, platform, false);
    assertTrue(resolver.resolve("org", "user", "anthropic").isEmpty());
    verify(store, never()).resolveKeyWithScope("org", "user", "openai");
  }
}
