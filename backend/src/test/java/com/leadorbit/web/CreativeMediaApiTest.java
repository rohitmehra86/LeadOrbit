package com.leadorbit.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.leadorbit.meta.MetaLaunchService;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:lo_creative_media_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
      "leadorbit.api-auth-required=true",
      "leadorbit.token-encryption-key=test-token-encryption-key-32b!!",
      "leadorbit.supabase.service-role-key=",
      "leadorbit.media.local-dir=target/test-media"
    })
class CreativeMediaApiTest {

  static final byte[] PNG = bytes(0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 'I', 'H');
  static final byte[] JPEG = bytes(0xFF, 0xD8, 0xFF, 0xE0, 0, 16, 'J', 'F', 'I', 'F', 0, 1);
  static final byte[] MP4 = bytes(0, 0, 0, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0);
  static final byte[] MOV = bytes(0, 0, 0, 0x14, 'f', 't', 'y', 'p', 'q', 't', ' ', ' ', 0, 0);

  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;
  @Autowired MetaLaunchService launchService;

  record Session(String token, String orgId) {}

  @Test
  void uploadsImageAndServesItThroughExpiringSignedLink() throws Exception {
    Session s = register("media");
    JsonNode up =
        json(upload(s, "image", "site photo.png", "image/png", PNG).andExpect(status().isOk()));
    assertThat(up.path("kind").asText()).isEqualTo("image");
    assertThat(up.path("contentType").asText()).isEqualTo("image/png");
    assertThat(up.path("fileName").asText()).isEqualTo("site_photo.png");
    String url = up.path("url").asText();
    assertThat(url).startsWith("/api/v1/public/media/" + up.path("id").asText() + "?exp=");

    // Public, unauthenticated, signed link serves the exact bytes.
    mvc.perform(get(url))
        .andExpect(status().isOk())
        .andExpect(content().contentType("image/png"))
        .andExpect(content().bytes(PNG));

    // Tampered or expired signatures are indistinguishable from missing files.
    mvc.perform(get(url + "tampered")).andExpect(status().isNotFound());
    String id = up.path("id").asText();
    mvc.perform(get("/api/v1/public/media/" + id + "?exp=1&sig=abc")).andExpect(status().isNotFound());
    // Malformed links (missing or non-numeric params) are 404 too, never 400/500.
    mvc.perform(get("/api/v1/public/media/" + id)).andExpect(status().isNotFound());
    mvc.perform(get("/api/v1/public/media/" + id + "?exp=soon&sig=abc")).andExpect(status().isNotFound());
    mvc.perform(get("/api/v1/public/media/" + id + "?exp=1")).andExpect(status().isNotFound());

    // Fresh link for drafts reopened later.
    mvc.perform(
            get("/api/v1/orgs/" + s.orgId() + "/creative-media/" + id + "/url")
                .header("Authorization", "Bearer " + s.token()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id));
  }

  @Test
  void validatesRealFileTypeNotDeclaredType() throws Exception {
    Session s = register("media-types");
    // Text renamed to .png with a spoofed content type.
    upload(s, "image", "fake.png", "image/png", "hello world, not an image".getBytes())
        .andExpect(status().isBadRequest());
    // Video bytes uploaded as an image.
    upload(s, "image", "clip.png", "image/png", MP4).andExpect(status().isBadRequest());
    // Image bytes uploaded as a video.
    upload(s, "video", "photo.mp4", "video/mp4", JPEG).andExpect(status().isBadRequest());
    upload(s, "banner", "a.png", "image/png", PNG).andExpect(status().isBadRequest());

    json(upload(s, "image", "a.jpg", "image/jpeg", JPEG).andExpect(status().isOk()));
    JsonNode mp4 = json(upload(s, "video", "tour.mp4", "video/mp4", MP4).andExpect(status().isOk()));
    assertThat(mp4.path("contentType").asText()).isEqualTo("video/mp4");
    // iPhone MOV is accepted (Meta takes MOV ad videos); content decides the type and extension.
    JsonNode mov =
        json(upload(s, "video", "tour.mov", "video/quicktime", MOV).andExpect(status().isOk()));
    assertThat(mov.path("contentType").asText()).isEqualTo("video/quicktime");
    JsonNode renamed =
        json(upload(s, "video", "renamed.mp4", "video/mp4", MOV).andExpect(status().isOk()));
    assertThat(renamed.path("fileName").asText()).endsWith(".mov");
    // Over the 50 MB video limit.
    byte[] big = Arrays.copyOf(MP4, 50 * 1024 * 1024 + 1);
    upload(s, "video", "big.mp4", "video/mp4", big)
        .andExpect(status().isPayloadTooLarge())
        .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("50 MB")));
    // Without Supabase, the browser must use the regular upload.
    mvc.perform(
            post("/api/v1/orgs/" + s.orgId() + "/creative-media/direct-uploads")
                .header("Authorization", "Bearer " + s.token())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"video\",\"fileName\":\"a.mp4\",\"contentType\":\"video/mp4\",\"sizeBytes\":10}"))
        .andExpect(status().isConflict());
    upload(s, "thumbnail", "cover.jpg", "image/jpeg", JPEG).andExpect(status().isOk());
  }

  @Test
  void assetsAreIsolatedPerOrganization() throws Exception {
    Session a = register("media-a");
    Session b = register("media-b");
    String idA = json(upload(a, "image", "a.png", "image/png", PNG)).path("id").asText();

    // B cannot reach A's org endpoints, and A's id is "not found" inside B's org.
    mvc.perform(
            get("/api/v1/orgs/" + a.orgId() + "/creative-media/" + idA + "/url")
                .header("Authorization", "Bearer " + b.token()))
        .andExpect(status().isForbidden());
    mvc.perform(
            get("/api/v1/orgs/" + b.orgId() + "/creative-media/" + idA + "/url")
                .header("Authorization", "Bearer " + b.token()))
        .andExpect(status().isNotFound());
    mvc.perform(
            multipart("/api/v1/orgs/" + a.orgId() + "/creative-media")
                .file(new MockMultipartFile("file", "x.png", "image/png", PNG))
                .param("kind", "image")
                .header("Authorization", "Bearer " + b.token()))
        .andExpect(status().isForbidden());

    // Launch-time resolution rejects another org's asset id and kind mismatches.
    Map<String, Object> plan = new HashMap<>();
    plan.put("creativeMediaType", "image");
    plan.put("creativeMediaId", idA);
    assertThatThrownBy(() -> resolve(b.orgId(), plan))
        .isInstanceOf(ResponseStatusException.class)
        .hasMessageContaining("not found");
    plan.put("creativeMediaType", "video");
    assertThatThrownBy(() -> resolve(a.orgId(), plan))
        .isInstanceOf(ResponseStatusException.class)
        .hasMessageContaining("expected video");
    plan.put("creativeMediaType", "image");
    assertThat(resolve(a.orgId(), plan)).isNotNull();
  }

  @Test
  void videoStorySpecIsValidJsonWithCoverImage() throws Exception {
    Method m =
        MetaLaunchService.class.getDeclaredMethod(
            "buildVideoData",
            String.class, String.class, String.class, String.class, String.class, String.class,
            String.class, String.class);
    m.setAccessible(true);
    String withHash =
        (String)
            m.invoke(
                null, "https://x.test/p/o/s", "2 & 3 BHK \"Flats\"", "Book a visit", "", "LEARN_MORE",
                "vid123", "hash9", null);
    JsonNode vd = mapper.readTree(withHash);
    assertThat(vd.path("video_id").asText()).isEqualTo("vid123");
    assertThat(vd.path("image_hash").asText()).isEqualTo("hash9");
    assertThat(vd.has("image_url")).isFalse();
    assertThat(vd.path("message").asText()).isEqualTo("2 & 3 BHK \"Flats\"");
    assertThat(vd.path("call_to_action").path("value").path("link").asText())
        .isEqualTo("https://x.test/p/o/s");

    JsonNode withUrl =
        mapper.readTree(
            (String) m.invoke(null, "https://x.test", "m", "t", "d", "SIGN_UP", "v", null, "https://cdn/t.jpg"));
    assertThat(withUrl.path("image_url").asText()).isEqualTo("https://cdn/t.jpg");
    assertThat(withUrl.path("link_description").asText()).isEqualTo("d");
  }

  private Object resolve(String orgId, Map<String, Object> plan) throws Exception {
    Method m =
        MetaLaunchService.class.getDeclaredMethod("resolveCreativeAssets", String.class, Map.class);
    m.setAccessible(true);
    try {
      return m.invoke(launchService, orgId, plan);
    } catch (java.lang.reflect.InvocationTargetException e) {
      throw (Exception) e.getCause();
    }
  }

  private ResultActions upload(Session s, String kind, String name, String type, byte[] data)
      throws Exception {
    return mvc.perform(
        multipart("/api/v1/orgs/" + s.orgId() + "/creative-media")
            .file(new MockMultipartFile("file", name, type, data))
            .param("kind", kind)
            .header("Authorization", "Bearer " + s.token()));
  }

  private Session register(String tag) throws Exception {
    String email = tag + "-" + System.nanoTime() + "@example.com";
    JsonNode body =
        json(
            mvc.perform(
                    post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                            """
                            {"email":"%s","password":"password123","fullName":"Owner","organizationName":"Org %s"}
                            """
                                .formatted(email, tag)))
                .andExpect(status().isOk()));
    return new Session(
        body.path("token").asText(), body.path("organizations").path(0).path("orgId").asText());
  }

  private JsonNode json(ResultActions r) throws Exception {
    return mapper.readTree(r.andReturn().getResponse().getContentAsString());
  }

  private static byte[] bytes(int... v) {
    byte[] out = new byte[v.length];
    for (int i = 0; i < v.length; i++) {
      out[i] = (byte) v[i];
    }
    return Arrays.copyOf(out, out.length);
  }
}
