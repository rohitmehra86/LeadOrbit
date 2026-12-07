package com.leadorbit.meta;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.leadorbit.config.MetaProperties;
import com.leadorbit.store.MetaConnectionStore;
import com.leadorbit.store.UserStore;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class MetaLeadgenSubscriptionServiceTest {

  MetaConnectionStore connections;
  MetaGraphClient graph;
  UserStore users;
  MetaProperties meta;
  MetaLeadgenSubscriptionService service;

  @BeforeEach
  void setUp() {
    connections = mock(MetaConnectionStore.class);
    graph = mock(MetaGraphClient.class);
    users = mock(UserStore.class);
    meta =
        new MetaProperties(
            "app123",
            "secret",
            "1234567890",
            "http://localhost/cb",
            "verify",
            false,
            false,
            "v21.0",
            "",
            "",
            "",
            "",
            "");
    service = new MetaLeadgenSubscriptionService(connections, graph, meta, users);
    when(connections.readLeadgenSubscription(anyString()))
        .thenReturn(
            new MetaConnectionStore.LeadgenSubscriptionPublic(
                "none", null, null, null, null, null, null, false));
    when(connections.toPublic(anyString()))
        .thenReturn(MetaConnectionStore.emptyPublic("org-1"));
  }

  @Test
  void successfulPageSubscriptionPersistsAndVerifies() throws Exception {
    when(graph.listGrantedScopes(anyString(), anyString(), anyString()))
        .thenReturn(Set.copyOf(MetaOAuthService.LEADGEN_SUBSCRIPTION_PERMISSIONS));
    when(graph.resolvePageAccessToken("user-tok", "page-1")).thenReturn(Optional.of("page-tok"));
    when(graph.ownsPage("user-tok", "page-1")).thenReturn(true);
    when(graph.subscribePageLeadgen("page-1", "page-tok"))
        .thenReturn(new MetaGraphClient.PageSubscriptionResult(true, true, "subscribed", null));
    when(graph.verifyPageLeadgenSubscription("page-1", "page-tok", "app123"))
        .thenReturn(new MetaGraphClient.PageSubscriptionResult(true, true, "leadgen", null));
    when(connections.readLeadgenSubscription("org-1"))
        .thenReturn(
            new MetaConnectionStore.LeadgenSubscriptionPublic(
                "subscribed", "leadgen", null, null, null, null, "idle", true));
    when(connections.toPublic("org-1"))
        .thenReturn(
            new MetaConnectionStore.PublicConnection(
                "org-1",
                null,
                null,
                "act",
                "page-1",
                null,
                null,
                null,
                null,
                true,
                null,
                "user",
                false,
                "u1",
                null,
                null,
                null,
                "subscribed",
                "leadgen",
                null,
                null,
                null,
                null,
                "idle",
                true,
                false));

    var result = service.subscribeAfterPageSave("org-1", "u1", "user-tok", "page-1", false);

    verify(connections).savePageAccessToken("org-1", "page-1", "page-tok");
    ArgumentCaptor<String> status = ArgumentCaptor.forClass(String.class);
    verify(connections, atLeastOnce())
        .updateLeadgenSubscription(
            eq("org-1"), status.capture(), any(), any(), any(), any(), anyBoolean());
    assertTrue(status.getAllValues().contains("subscribed") || "subscribed".equals(result.get("status")));
    assertEquals("subscribed", result.get("status"));
    verify(users).audit(eq("org-1"), eq("u1"), eq("meta.leadgen.subscribe"), anyString());
  }

  @Test
  void subscriptionFailureDoesNotClaimSuccess() throws Exception {
    when(graph.listGrantedScopes(anyString(), anyString(), anyString()))
        .thenReturn(Set.copyOf(MetaOAuthService.LEADGEN_SUBSCRIPTION_PERMISSIONS));
    when(graph.resolvePageAccessToken("user-tok", "page-1")).thenReturn(Optional.of("page-tok"));
    when(graph.ownsPage("user-tok", "page-1")).thenReturn(true);
    when(graph.subscribePageLeadgen("page-1", "page-tok"))
        .thenReturn(
            new MetaGraphClient.PageSubscriptionResult(
                false, false, "Graph rejected subscribe", 100));

    assertThrows(
        IllegalStateException.class,
        () -> service.subscribeAfterPageSave("org-1", "u1", "user-tok", "page-1", false));
    verify(connections)
        .updateLeadgenSubscription(
            eq("org-1"),
            eq("failed"),
            isNull(),
            any(),
            contains("Graph rejected"),
            eq("retryable"),
            eq(false));
  }

  @Test
  void missingPagesManageMetadataRequiresReauth() throws Exception {
    when(graph.listGrantedScopes(anyString(), anyString(), anyString()))
        .thenReturn(Set.of("pages_show_list", "leads_retrieval"));

    InsufficientMetaPermissionException ex =
        assertThrows(
            InsufficientMetaPermissionException.class,
            () -> service.subscribeAfterPageSave("org-1", "u1", "user-tok", "page-1", false));
    assertTrue(ex.getMessage().contains("pages_manage_metadata"));
    verify(connections)
        .updateLeadgenSubscription(
            eq("org-1"),
            eq("reauth_required"),
            isNull(),
            eq("permission"),
            anyString(),
            eq("needs_reauth"),
            eq(false));
    verify(connections, never()).savePageAccessToken(any(), any(), any());
  }

  @Test
  void invalidExpiredPageTokenMarksReauthOnRetry() {
    when(connections.findSecrets("org-1"))
        .thenReturn(
            Optional.of(
                new MetaConnectionStore.Connection(
                    "org-1",
                    "user-tok",
                    "act",
                    "page-1",
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    "u1",
                    "user",
                    "[]",
                    null,
                    null,
                    null)));
    when(connections.findPageAccessToken("org-1")).thenReturn(Optional.empty());
    try {
      when(graph.resolvePageAccessToken("user-tok", "page-1")).thenReturn(Optional.empty());
    } catch (Exception e) {
      fail(e);
    }

    assertThrows(
        InsufficientMetaPermissionException.class,
        () -> service.retrySubscription("org-1", "u1"));
    verify(connections)
        .updateLeadgenSubscription(
            eq("org-1"),
            eq("reauth_required"),
            isNull(),
            eq("page_token"),
            contains("reconnect"),
            eq("needs_reauth"),
            eq(false));
  }

  @Test
  void verifyUsesGetSubscribedApps() throws Exception {
    when(connections.findSecrets("org-1"))
        .thenReturn(
            Optional.of(
                new MetaConnectionStore.Connection(
                    "org-1",
                    "user-tok",
                    "act",
                    "page-1",
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    "u1",
                    "user",
                    "[]",
                    null,
                    null,
                    null)));
    when(connections.findPageAccessToken("org-1")).thenReturn(Optional.of("page-tok"));
    when(graph.verifyPageLeadgenSubscription("page-1", "page-tok", "app123"))
        .thenReturn(new MetaGraphClient.PageSubscriptionResult(true, true, "leadgen", null));
    when(connections.readLeadgenSubscription("org-1"))
        .thenReturn(
            new MetaConnectionStore.LeadgenSubscriptionPublic(
                "subscribed", "leadgen", null, null, null, null, "idle", true));
    when(connections.toPublic("org-1"))
        .thenReturn(
            new MetaConnectionStore.PublicConnection(
                "org-1",
                null,
                null,
                "act",
                "page-1",
                null,
                null,
                null,
                null,
                true,
                null,
                "user",
                false,
                "u1",
                null,
                null,
                null,
                "subscribed",
                "leadgen",
                null,
                null,
                null,
                null,
                "idle",
                true,
                false));

    var result = service.verifySubscription("org-1");
    assertEquals("subscribed", result.get("status"));
    verify(graph).verifyPageLeadgenSubscription("page-1", "page-tok", "app123");
  }

  @Test
  void retrySubscriptionReusesStoredPageToken() throws Exception {
    when(connections.findSecrets("org-1"))
        .thenReturn(
            Optional.of(
                new MetaConnectionStore.Connection(
                    "org-1",
                    "user-tok",
                    "act",
                    "page-1",
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    "u1",
                    "user",
                    "[]",
                    null,
                    null,
                    null)));
    when(connections.findPageAccessToken("org-1")).thenReturn(Optional.of("page-tok"));
    when(graph.listGrantedScopes(anyString(), anyString(), anyString()))
        .thenReturn(Set.copyOf(MetaOAuthService.LEADGEN_SUBSCRIPTION_PERMISSIONS));
    when(graph.subscribePageLeadgen("page-1", "page-tok"))
        .thenReturn(new MetaGraphClient.PageSubscriptionResult(true, true, "subscribed", null));
    when(graph.verifyPageLeadgenSubscription("page-1", "page-tok", "app123"))
        .thenReturn(new MetaGraphClient.PageSubscriptionResult(true, true, "leadgen", null));
    when(connections.readLeadgenSubscription("org-1"))
        .thenReturn(
            new MetaConnectionStore.LeadgenSubscriptionPublic(
                "subscribed", "leadgen", null, null, null, null, "idle", true));
    when(connections.toPublic("org-1")).thenReturn(MetaConnectionStore.emptyPublic("org-1"));

    service.retrySubscription("org-1", "u1");
    verify(graph, never()).resolvePageAccessToken(anyString(), anyString());
    verify(graph).subscribePageLeadgen("page-1", "page-tok");
  }
}
