package com.leadorbit.meta;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(
    properties = {
      "leadorbit.api-auth-required=true",
      "leadorbit.meta.demo-mode=false",
      "leadorbit.meta.app-id=1828424055013488",
      "leadorbit.meta.app-secret=test-app-secret-not-real",
      "leadorbit.meta.login-config-id=29725140923748718",
      "leadorbit.meta.oauth-redirect-uri=https://leadorbit-tsaf.onrender.com/api/v1/meta/oauth/callback",
      "spring.datasource.url=jdbc:h2:mem:lo_meta_start_url;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH"
    })
class MetaOAuthStartUrlTest {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;

  String token;
  String orgId;

  @BeforeEach
  void register() throws Exception {
    MvcResult res =
        mvc.perform(
                post("/api/v1/auth/register")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"email":"oauth-url-%d@example.com","password":"password12","fullName":"Url User","organizationName":"Url Org %d"}
                        """
                            .formatted(System.nanoTime(), System.nanoTime())))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode body = mapper.readTree(res.getResponse().getContentAsString());
    token = body.path("token").asText();
    orgId = body.path("organizations").path(0).path("orgId").asText();
  }

  @Test
  void liveStartUrlUsesConfigIdCodeGrantAndOverride() throws Exception {
    MvcResult res =
        mvc.perform(
                post("/api/v1/orgs/" + orgId + "/meta/oauth/start")
                    .header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("ready"))
            .andExpect(jsonPath("$.configId").value("29725140923748718"))
            .andReturn();
    String url = mapper.readTree(res.getResponse().getContentAsString()).path("url").asText();
    assertTrue(url.contains("config_id=29725140923748718"));
    assertTrue(url.contains("response_type=code"));
    assertTrue(url.contains("override_default_response_type=true"));
    assertTrue(url.contains("client_id=1828424055013488"));
    assertTrue(
        url.contains(
            "redirect_uri="
                + java.net.URLEncoder.encode(
                    "https://leadorbit-tsaf.onrender.com/api/v1/meta/oauth/callback",
                    java.nio.charset.StandardCharsets.UTF_8)));
    assertFalse(url.contains("scope="), "Login for Business should not send scope when using config_id");
  }
}
