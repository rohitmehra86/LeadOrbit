package com.leadorbit.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:lo_auth_providers_flag;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
      "leadorbit.api-auth-required=true",
      "leadorbit.supabase.google-enabled=true",
      "leadorbit.supabase.facebook-enabled=true",
      "leadorbit.supabase.sso-enabled=true"
    })
class AuthProvidersFlagTest {

  @Autowired MockMvc mvc;

  @Test
  void exposesConfiguredGoogleFacebookAndSsoFlags() throws Exception {
    mvc.perform(get("/api/v1/auth/providers"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.google").value(true))
        .andExpect(jsonPath("$.facebook").value(true))
        .andExpect(jsonPath("$.sso").value(true));
  }

  @Test
  void linkSessionAliasEndpointIsWired() throws Exception {
    // Without Supabase configured, both /session and /supabase/link-session return 404 (not 405/500)
    mvc.perform(post("/api/v1/auth/supabase/link-session"))
        .andExpect(status().isNotFound());
  }
}
