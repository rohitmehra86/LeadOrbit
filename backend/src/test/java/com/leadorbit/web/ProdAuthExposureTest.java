package com.leadorbit.web;

import static org.assertj.core.api.Assertions.assertThat;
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
      "spring.datasource.url=jdbc:h2:mem:lo_prod_exposure_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
      "leadorbit.api-auth-required=true",
      "leadorbit.auth.expose-dev-links=false",
      "leadorbit.token-encryption-key=test-token-encryption-key-32b!!"
    })
class ProdAuthExposureTest {

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;

  @Test
  void forgotPasswordAndRegisterNeverLeakSensitiveLinksWhenExposeDevLinksIsFalse() throws Exception {
    String email = "prod-safe-" + System.nanoTime() + "@example.com";
    MvcResult reg =
        mvc.perform(
                post("/api/v1/auth/register")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        "{\"email\":\""
                            + email
                            + "\",\"password\":\"password123\",\"fullName\":\"Prod Safe\",\"organizationName\":\"Prod Org\"}"))
            .andExpect(status().isOk())
            .andReturn();
    JsonNode regJson = mapper.readTree(reg.getResponse().getContentAsString());
    assertThat(regJson.has("verifyUrl")).isFalse();

    MvcResult forgotExisting =
        mvc.perform(
                post("/api/v1/auth/password/forgot")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + email + "\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.ok").value(true))
            .andReturn();
    JsonNode existingJson = mapper.readTree(forgotExisting.getResponse().getContentAsString());
    assertThat(existingJson.has("resetUrl")).isFalse();
    assertThat(existingJson.has("delivered")).isFalse();
    assertThat(existingJson.has("provider")).isFalse();

    MvcResult forgotUnknown =
        mvc.perform(
                post("/api/v1/auth/password/forgot")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"nobody-here@example.com\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.ok").value(true))
            .andReturn();
    assertThat(forgotExisting.getResponse().getContentAsString())
        .isEqualTo(forgotUnknown.getResponse().getContentAsString());
  }
}
