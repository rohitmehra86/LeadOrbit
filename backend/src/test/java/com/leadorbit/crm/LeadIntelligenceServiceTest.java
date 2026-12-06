package com.leadorbit.crm;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.ai.AiConfigResolver;
import com.leadorbit.ai.ProviderAiGateway;
import com.leadorbit.store.LeadStore;
import com.leadorbit.store.LeadStore.Lead;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class LeadIntelligenceServiceTest {

  @Test
  void ruleScoreLabelsPredictionAndSegments() throws Exception {
    LeadStore leads = mock(LeadStore.class);
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    AiConfigResolver ai = mock(AiConfigResolver.class);
    ProviderAiGateway gateway = mock(ProviderAiGateway.class);
    when(ai.hasAnyConfiguration(any(), any())).thenReturn(false);
    when(leads.findLead("org", "lead1"))
        .thenReturn(
            Optional.of(
                new Lead(
                    "lead1",
                    "org",
                    "camp",
                    "page",
                    "Anita",
                    "a@example.com",
                    "+919999999999",
                    "meta_instant_form",
                    "new",
                    null,
                    "prop",
                    null,
                    null,
                    "2026-01-01")));
    when(jdbc.update(anyString(), ArgumentMatchers.<Object>any())).thenReturn(1);
    when(jdbc.update(
            anyString(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any(),
            any()))
        .thenReturn(1);
    when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<Map<String, Object>>>any(), any()))
        .thenReturn(List.of(Map.of("hotThreshold", 75, "warmThreshold", 45, "enableAi", true)));

    LeadIntelligenceService svc =
        new LeadIntelligenceService(leads, jdbc, ai, gateway, new ObjectMapper());
    Map<String, Object> out = svc.scoreLead("org", "user", "lead1", true);
    assertEquals(true, out.get("prediction"));
    assertTrue(out.get("disclaimer").toString().toLowerCase().contains("prediction"));
    assertTrue(out.get("score") instanceof Number);
    assertNotNull(out.get("segment"));
    assertTrue(List.of("hot", "warm", "cold").contains(String.valueOf(out.get("segment"))));
  }
}
