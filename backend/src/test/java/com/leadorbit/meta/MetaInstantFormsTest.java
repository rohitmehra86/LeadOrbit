package com.leadorbit.meta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MetaInstantFormsTest {
  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void formIsHigherIntentWithNamePhoneAndTimeline() throws Exception {
    Map<String, Object> body =
        MetaInstantForms.formBody(
            "Gilco form", "Gilco \"Flats\"", "English", "https://app.test/privacy", null, "https://app.test/p/o/gilco");
    assertEquals("true", body.get("is_optimized_for_quality"));
    assertEquals("true", body.get("block_display_for_non_targeted_viewer"));
    assertEquals("EN_US", body.get("locale"));
    JsonNode q = mapper.readTree((String) body.get("questions"));
    assertEquals("FULL_NAME", q.get(0).path("type").asText());
    assertEquals("phone_number", q.get(1).path("key").asText());
    assertEquals("buy_timeline", q.get(2).path("key").asText());
    assertEquals(4, q.get(2).path("options").size());
    JsonNode pp = mapper.readTree((String) body.get("privacy_policy"));
    assertEquals("https://app.test/privacy", pp.path("url").asText());
    JsonNode ty = mapper.readTree((String) body.get("thank_you_page"));
    assertEquals("VIEW_WEBSITE", ty.path("button_type").asText());
    assertEquals("https://app.test/p/o/gilco", ty.path("website_url").asText());
    assertTrue(ty.path("body").asText().contains("Gilco \"Flats\""));
  }

  @Test
  void thankYouButtonOpensWhatsAppWhenNumberSet() throws Exception {
    Map<String, Object> body =
        MetaInstantForms.formBody("f", "Gilco & Co", "Hindi", "https://x/privacy", "919876543210", "https://x/p");
    assertEquals("HI_IN", body.get("locale"));
    JsonNode ty = mapper.readTree((String) body.get("thank_you_page"));
    assertEquals("Chat on WhatsApp", ty.path("button_text").asText());
    assertEquals(
        "https://wa.me/919876543210?text=Hi%2C%20I%20just%20enquired%20about%20Gilco%20%26%20Co.%20Please%20share%20the%20details.",
        ty.path("website_url").asText());
  }

  @Test
  void longFormNamesAreCut() {
    assertEquals(100, ((String) MetaInstantForms.formBody("n".repeat(150), "p", null, "u", null, "f").get("name")).length());
  }

  @Test
  void creativesPointAtTheForm() throws Exception {
    JsonNode ld =
        mapper.readTree(MetaInstantForms.linkData("P", "H", "", "BOOK_NOW", "hash", null, "form1"));
    assertEquals("https://fb.me/", ld.path("link").asText());
    assertEquals("SIGN_UP", ld.at("/call_to_action/type").asText());
    assertEquals("form1", ld.at("/call_to_action/value/lead_gen_form_id").asText());
    assertFalse(ld.has("description"));

    JsonNode vd =
        mapper.readTree(
            MetaInstantForms.videoData("P", "H", "D", "get_quote", "v1", null, "https://t", "form2"));
    assertEquals("GET_QUOTE", vd.at("/call_to_action/type").asText());
    assertEquals("https://fb.me/", vd.at("/call_to_action/value/link").asText());
    assertEquals("form2", vd.at("/call_to_action/value/lead_gen_form_id").asText());
    assertEquals("https://t", vd.path("image_url").asText());
  }

  @Test
  void failureSaysHowToFixIt() {
    assertTrue(MetaInstantForms.explainFailure("User must accept terms of service").contains(MetaInstantForms.TOS_URL));
    assertTrue(MetaInstantForms.explainFailure(null).contains("Lead form page"));
  }
}
