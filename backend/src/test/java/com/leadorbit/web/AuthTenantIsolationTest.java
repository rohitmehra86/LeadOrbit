package com.leadorbit.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
      "spring.datasource.url=jdbc:h2:mem:lo_auth_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
      "leadorbit.api-auth-required=true"
    })
class AuthTenantIsolationTest {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;

  @Test
  void registerLoginAndRejectCrossTenantLeadAccess() throws Exception {
    String emailA = "owner-a-" + System.nanoTime() + "@example.com";
    String emailB = "owner-b-" + System.nanoTime() + "@example.com";

    MvcResult regA =
        mvc.perform(
                post("/api/v1/auth/register")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"email":"%s","password":"password123","fullName":"Owner A","organizationName":"Org A"}
                        """
                            .formatted(emailA)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.token").isNotEmpty())
            .andReturn();

    MvcResult regB =
        mvc.perform(
                post("/api/v1/auth/register")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"email":"%s","password":"password123","fullName":"Owner B","organizationName":"Org B"}
                        """
                            .formatted(emailB)))
            .andExpect(status().isOk())
            .andReturn();

    JsonNode a = mapper.readTree(regA.getResponse().getContentAsString());
    JsonNode b = mapper.readTree(regB.getResponse().getContentAsString());
    String tokenA = a.path("token").asText();
    String orgB = b.path("organizations").path(0).path("orgId").asText();

    mvc.perform(get("/api/v1/orgs/" + orgB + "/leads").header("Authorization", "Bearer " + tokenA))
        .andExpect(status().isForbidden());

    mvc.perform(
            get("/api/v1/orgs/" + orgB + "/properties").header("Authorization", "Bearer " + tokenA))
        .andExpect(status().isForbidden());

    mvc.perform(
            get("/api/v1/orgs/" + orgB + "/marketing-analytics")
                .header("Authorization", "Bearer " + tokenA))
        .andExpect(status().isForbidden());

    mvc.perform(
            get("/api/v1/orgs/" + orgB + "/notifications")
                .header("Authorization", "Bearer " + tokenA))
        .andExpect(status().isForbidden());

    mvc.perform(get("/api/v1/orgs/" + orgB + "/leads"))
        .andExpect(status().isUnauthorized());
  }
}
