package com.leadorbit.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class SupabaseStorageServiceTest {

  private static SupabaseStorageService svc(String key) {
    return new SupabaseStorageService(
        new ObjectMapper(), "https://example.supabase.co/", key, "leadorbit-media", true);
  }

  @Test
  void newSecretKeysGoOnlyInApikeyHeader() {
    SupabaseStorageService s = svc("sb_secret_abc123");
    assertThat(s.configured()).isTrue();
    assertThat(s.keyProblem()).isNull();
    assertThat(s.authHeaders()).containsExactly("apikey", "sb_secret_abc123");
  }

  @Test
  void legacyServiceRoleJwtAlsoSentAsBearer() {
    SupabaseStorageService s = svc("eyJhbGciOiJIUzI1NiJ9.e30.sig");
    assertThat(s.configured()).isTrue();
    assertThat(s.authHeaders())
        .containsExactly(
            "apikey", "eyJhbGciOiJIUzI1NiJ9.e30.sig",
            "Authorization", "Bearer eyJhbGciOiJIUzI1NiJ9.e30.sig");
  }

  @Test
  void publishableKeyIsRejectedAsMisconfiguration() {
    SupabaseStorageService s = svc("sb_publishable_xyz");
    assertThat(s.configured()).isFalse();
    assertThat(s.keyProblem()).contains("publishable").contains("sb_secret_");
    assertThat(s.status().get("keyProblem").toString()).contains("publishable");
  }

  /** Bodies captured from Supabase Storage on 8 Dec 2026 (bucket size limit + MIME allow-list). */
  @Test
  void mapsRealStorageRejectionsToReasonCodes() {
    assertThat(
            SupabaseStorageService.storageRejection(
                400,
                "{\"statusCode\":\"413\",\"error\":\"Payload too large\",\"message\":\"The object exceeded the maximum allowed size\",\"code\":\"EntityTooLarge\"}"))
        .isEqualTo("too_large");
    assertThat(
            SupabaseStorageService.storageRejection(
                400,
                "{\"statusCode\":\"415\",\"error\":\"invalid_mime_type\",\"message\":\"mime type video/quicktime is not supported\",\"code\":\"InvalidMimeType\"}"))
        .isEqualTo("type_not_allowed");
    assertThat(SupabaseStorageService.storageRejection(500, "{\"error\":\"internal\"}"))
        .isEqualTo("storage_http_500");
    assertThat(SupabaseStorageService.storageRejection(413, null)).isEqualTo("too_large");
  }

  @Test
  void rejectionMessagesAreActionable() {
    assertThat(CreativeMediaService.storageRejected("too_large", true).getStatusCode().value())
        .isEqualTo(413);
    assertThat(CreativeMediaService.storageRejected("too_large", true).getReason())
        .contains("Compress");
    assertThat(CreativeMediaService.storageRejected("type_not_allowed", true).getReason())
        .contains("MP4");
    assertThat(CreativeMediaService.storageRejected("storage_http_500", false).getStatusCode().value())
        .isEqualTo(502);
  }

  @Test
  void blankKeyIsNotConfigured() {
    assertThat(svc("").configured()).isFalse();
    assertThat(svc("").keyProblem()).isNull();
  }

  @Test
  void assertOrgPathBlocksCrossTenantAndTraversal() {
    SupabaseStorageService s = svc("sb_secret_abc123");
    s.assertOrgPath("org-a", "org-a/ai-images/x.png");
    assertThatThrownBy(() -> s.assertOrgPath("org-a", "org-b/ai-images/x.png"))
        .isInstanceOf(ResponseStatusException.class)
        .hasMessageContaining("Cross-tenant");
    assertThatThrownBy(() -> s.assertOrgPath("org-a", "../org-a/secret.png"))
        .isInstanceOf(ResponseStatusException.class);
    assertThatThrownBy(() -> s.assertOrgPath("org-a", "/org-a/x.png"))
        .isInstanceOf(ResponseStatusException.class);
  }

  @Test
  void preferSignedUrlsEnabledByDefaultInStatus() {
    assertThat(svc("sb_secret_abc123").status().get("preferSignedUrls")).isEqualTo(true);
  }
}
