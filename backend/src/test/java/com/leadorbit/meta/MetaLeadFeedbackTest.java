package com.leadorbit.meta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.MetaConnectionStore;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** CRM stage changes are sent to Meta (Conversions API for CRM) so it learns which leads buy. */
class MetaLeadFeedbackTest {

  private LeadStore leads;
  private MetaConnectionStore connections;
  private MetaGraphClient graph;
  private MetaLeadFeedback feedback;

  private static final LeadStore.Lead LEAD =
      new LeadStore.Lead(
          "l1", "o1", "c1", null, "Asha", " Asha@Example.com ", "098765 43210", "meta_leadgen",
          "site_visit", null, null, null, null, null);

  private static MetaConnectionStore.Connection conn(String token, String pixel) {
    return new MetaConnectionStore.Connection(
        "o1", token, "act_1", "p1", pixel, null, null, null, null, null, null, null, null, null, null, null, null);
  }

  @BeforeEach
  void setUp() {
    leads = mock(LeadStore.class);
    connections = mock(MetaConnectionStore.class);
    graph = mock(MetaGraphClient.class);
    feedback = new MetaLeadFeedback(leads, connections, graph, new ObjectMapper());
  }

  @Test
  void eventIsMatchedByMetaLeadIdAndHashedContact() {
    Map<String, Object> e = MetaLeadFeedback.event(LEAD, "fb9", "site_visit", Instant.ofEpochSecond(1_700_000_000));
    assertEquals("Site visit", e.get("event_name"));
    assertEquals(1_700_000_000L, e.get("event_time"));
    assertEquals("system_generated", e.get("action_source"));
    assertEquals("l1:site_visit", e.get("event_id"));
    Map<?, ?> user = (Map<?, ?>) e.get("user_data");
    assertEquals("fb9", user.get("lead_id"));
    assertEquals(List.of(MetaLeadFeedback.sha256("919876543210")), user.get("ph"));
    assertEquals(List.of(MetaLeadFeedback.sha256("asha@example.com")), user.get("em"));
    assertEquals("crm", ((Map<?, ?>) e.get("custom_data")).get("event_source"));
  }

  @Test
  void phoneNumbersAreNormalisedForIndia() {
    assertEquals("919876543210", MetaLeadFeedback.normalPhone("+91 98765-43210"));
    assertEquals("919876543210", MetaLeadFeedback.normalPhone("9876543210"));
    assertNull(MetaLeadFeedback.normalPhone("12345"));
    assertNull(MetaLeadFeedback.normalPhone(null));
  }

  @Test
  void sendsToTheLinkedPixelAndNotesItOnTheLead() throws Exception {
    when(leads.findMetaLeadgenId("o1", "l1")).thenReturn(Optional.of("fb9"));
    when(connections.findSecrets("o1")).thenReturn(Optional.of(conn("tok", "px1")));

    feedback.send("o1", LEAD, "site_visit");

    ArgumentCaptor<String> data = ArgumentCaptor.forClass(String.class);
    verify(graph).sendDatasetEvents(eq("px1"), eq("tok"), data.capture());
    assertTrue(data.getValue().contains("\"lead_id\":\"fb9\""));
    verify(leads).addActivity(eq("o1"), eq("l1"), isNull(), eq("meta_feedback"), contains("Site visit"));
  }

  @Test
  void withoutAPixelTheAdAccountsFirstPixelIsUsed() throws Exception {
    when(leads.findMetaLeadgenId("o1", "l1")).thenReturn(Optional.of("fb9"));
    when(connections.findSecrets("o1")).thenReturn(Optional.of(conn("tok", null)));
    when(graph.listPixels("tok", "act_1")).thenReturn(List.of(new MetaGraphClient.NamedId("px7", "Main")));

    feedback.send("o1", LEAD, "won");

    verify(graph).sendDatasetEvents(eq("px7"), eq("tok"), contains("\"Won\""));
  }

  @Test
  void websiteLeadsAndDemoAccountsAreSkipped() throws Exception {
    when(leads.findMetaLeadgenId("o1", "l1")).thenReturn(Optional.empty());
    feedback.send("o1", LEAD, "won");

    when(leads.findMetaLeadgenId("o1", "l1")).thenReturn(Optional.of("fb9"));
    when(connections.findSecrets("o1")).thenReturn(Optional.of(conn(MetaDemoSupport.TOKEN_PREFIX + "x", "px1")));
    feedback.send("o1", LEAD, "won");

    verify(graph, never()).sendDatasetEvents(anyString(), anyString(), anyString());
    verify(leads, never()).addActivity(any(), any(), any(), any(), any());
  }

  @Test
  void aMetaErrorIsNotedOnTheLeadInsteadOfFailing() throws Exception {
    when(leads.findMetaLeadgenId("o1", "l1")).thenReturn(Optional.of("fb9"));
    when(connections.findSecrets("o1")).thenReturn(Optional.of(conn("tok", "px1")));
    when(graph.sendDatasetEvents(anyString(), anyString(), anyString()))
        .thenThrow(new IllegalStateException("Invalid parameter"));

    feedback.send("o1", LEAD, "qualified");

    verify(leads).addActivity(eq("o1"), eq("l1"), isNull(), eq("meta_feedback"), contains("Couldn't tell Meta"));
  }
}
