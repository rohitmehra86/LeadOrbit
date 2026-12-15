package com.leadorbit.web;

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
import org.springframework.test.web.servlet.ResultActions;

/** Lead page form: phone is required, email optional (Indian property buyers). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:lo_public_form_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
      "leadorbit.api-auth-required=true",
      "leadorbit.token-encryption-key=test-token-encryption-key-32b!!"
    })
class PublicLeadFormTest {
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;

  @Test
  void phoneRequiredEmailOptional() throws Exception {
    String org = registerOrg();
    submit(org, "{\"fullName\":\"Rahul\",\"phone\":\"98765 43210\"}")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.item.phone").value("98765 43210"));
    submit(org, "{\"fullName\":\"Asha\",\"phone\":\"+91 99999 11111\",\"email\":\"asha@example.com\"}")
        .andExpect(status().isCreated());
    submit(org, "{\"fullName\":\"NoPhone\",\"email\":\"np@example.com\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.detail").value("Please enter a valid mobile number"));
    submit(org, "{\"fullName\":\"Short\",\"phone\":\"12345\"}").andExpect(status().isBadRequest());
    submit(org, "{\"fullName\":\"BadMail\",\"phone\":\"9876500000\",\"email\":\"nope\"}")
        .andExpect(status().isBadRequest());
    submit(org, "{\"phone\":\"9876500001\"}").andExpect(status().isBadRequest());
  }

  private ResultActions submit(String org, String body) throws Exception {
    return mvc.perform(
        post("/api/v1/public/forms/" + org + "/submit")
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private String registerOrg() throws Exception {
    String email = "form-" + System.nanoTime() + "@example.com";
    JsonNode body =
        mapper.readTree(
            mvc.perform(
                    post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            "{\"email\":\"%s\",\"password\":\"password123\",\"fullName\":\"Owner\",\"organizationName\":\"Form Org\"}"
                                .formatted(email)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
    return body.path("organizations").path(0).path("orgId").asText();
  }
}
