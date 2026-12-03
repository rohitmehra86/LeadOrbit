package com.leadorbit.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Meta Connect must reject anonymous/legacy callers even when API_AUTH_REQUIRED=false
 * (Render cutover mode).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(
    properties = {
      "leadorbit.api-auth-required=false",
      "leadorbit.meta.demo-mode=true",
      "leadorbit.meta.app-id=",
      "leadorbit.meta.app-secret=",
      "spring.datasource.url=jdbc:h2:mem:lo_meta_auth_required;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH"
    })
class MetaOAuthAuthRequiredTest {

  @Autowired MockMvc mvc;

  @Test
  void unauthenticatedOauthStartRejected() throws Exception {
    mvc.perform(post("/api/v1/orgs/any-org/meta/oauth/start")).andExpect(status().isUnauthorized());
  }

  @Test
  void unauthenticatedOauthCompleteRejected() throws Exception {
    mvc.perform(
            post("/api/v1/orgs/any-org/meta/oauth/complete")
                .contentType("application/json")
                .content("{\"nonce\":\"x\",\"adAccountId\":\"act_1\",\"pageId\":\"1\"}"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void unauthenticatedDisconnectRejected() throws Exception {
    mvc.perform(post("/api/v1/orgs/any-org/meta/oauth/disconnect"))
        .andExpect(status().isUnauthorized());
  }
}
