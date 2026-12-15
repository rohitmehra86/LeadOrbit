package com.leadorbit.meta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class MetaWhatsAppAdsTest {
  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void defaultGreetingNamesTheCampaign() {
    assertEquals(
        "Hi! Thanks for your interest in Gilco Flats. How can we help you?",
        MetaWhatsAppAds.greeting("  ", "Gilco Flats"));
    assertEquals("Hello", MetaWhatsAppAds.greeting(" Hello ", "x"));
    assertEquals(300, MetaWhatsAppAds.greeting("a".repeat(500), "x").length());
  }

  @Test
  void questionsAreTrimmedDedupedAndCappedAtThree() {
    assertEquals(MetaWhatsAppAds.DEFAULT_QUESTIONS, MetaWhatsAppAds.questions(null));
    assertEquals(MetaWhatsAppAds.DEFAULT_QUESTIONS, MetaWhatsAppAds.questions(List.of(" ", "")));
    assertEquals(
        List.of("Price?", "Brochure", "Visit"),
        MetaWhatsAppAds.questions(Arrays.asList(" Price? ", null, "Price?", "Brochure", "Visit", "Loan")));
    assertEquals(80, MetaWhatsAppAds.questions(List.of("q".repeat(120))).get(0).length());
  }

  @Test
  void welcomeMessageIsMetasIceBreakerFormat() throws Exception {
    JsonNode w =
        mapper.readTree(MetaWhatsAppAds.welcomeMessage("Hi \"there\"\nwelcome", List.of("A?", "B")));
    assertEquals("VISUAL_EDITOR", w.path("type").asText());
    assertEquals(2, w.path("version").asInt());
    assertEquals("welcome_message", w.path("landing_screen_type").asText());
    JsonNode tf = w.path("text_format");
    assertEquals("ice_breakers", tf.path("customer_action_type").asText());
    assertEquals("Hi \"there\"\nwelcome", tf.path("message").path("text").asText());
    assertEquals("B", tf.path("message").path("ice_breakers").get(1).path("title").asText());
  }

  @Test
  void imageCreativeOpensWhatsApp() throws Exception {
    String welcome = MetaWhatsAppAds.welcomeMessage("Hi", List.of("Price?"));
    JsonNode ld =
        mapper.readTree(MetaWhatsAppAds.linkData("Primary", "Head", "", "hash1", "http://x", welcome));
    assertEquals("https://api.whatsapp.com/send", ld.path("link").asText());
    assertEquals("hash1", ld.path("image_hash").asText());
    assertFalse(ld.has("picture"));
    assertFalse(ld.has("description"));
    assertEquals("WHATSAPP_MESSAGE", ld.path("call_to_action").path("type").asText());
    assertEquals(
        "WHATSAPP", ld.path("call_to_action").path("value").path("app_destination").asText());
    // Sent as a JSON-encoded string, which must round-trip to the welcome object.
    assertTrue(ld.path("page_welcome_message").isTextual());
    assertEquals(
        "Price?",
        mapper
            .readTree(ld.path("page_welcome_message").asText())
            .at("/text_format/message/ice_breakers/0/title")
            .asText());
  }

  @Test
  void videoCreativeOpensWhatsAppWithCover() throws Exception {
    String welcome = MetaWhatsAppAds.welcomeMessage("Hi", List.of("Price?"));
    JsonNode vd =
        mapper.readTree(
            MetaWhatsAppAds.videoData("P", "H", "D", "vid9", null, "https://thumb", welcome));
    assertEquals("vid9", vd.path("video_id").asText());
    assertEquals("https://thumb", vd.path("image_url").asText());
    assertEquals("D", vd.path("link_description").asText());
    assertEquals("WHATSAPP_MESSAGE", vd.path("call_to_action").path("type").asText());
    assertTrue(vd.path("page_welcome_message").isTextual());
  }

  @Test
  void failureMessageSaysWhereToLinkTheNumber() {
    assertTrue(MetaWhatsAppAds.explainFailure("Invalid parameter").endsWith("Meta said: Invalid parameter"));
    assertTrue(MetaWhatsAppAds.explainFailure(null).contains("Linked accounts → WhatsApp"));
  }
}
