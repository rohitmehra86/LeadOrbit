package com.leadorbit.store;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@ActiveProfiles("local")
@TestPropertySource(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:lo_creator_revoke;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
      "leadorbit.api-auth-required=true",
      "leadorbit.token-encryption-key=test-token-encryption-key-32b!!"
    })
class AiCreatorRevokeTest {

  @Autowired AiCreatorStore creators;

  @Test
  void revokePreservesConsentAuditAndClearsMedia() {
    String org = "org-creator-" + System.nanoTime();
    var created =
        creators.create(
            org,
            "manager-1",
            "Presenter A",
            "https://example/photo.jpg",
            "https://example/ref.jpg",
            org + "/creators/ref.jpg",
            "voice-1",
            "en",
            "desk host",
            true,
            "I consent to likeness use for AI avatars.");
    creators.markProvider(org, created.id(), "avatar-xyz", "ready", null);

    var revoked = creators.revoke(org, created.id(), "manager-1");
    assertThat(revoked.status()).isEqualTo("revoked");
    assertThat(revoked.providerAvatarId()).isNull();
    assertThat(revoked.consentAccepted()).isTrue();
    assertThat(revoked.consentText()).isEqualTo("I consent to likeness use for AI avatars.");
    assertThat(revoked.consentBy()).isEqualTo("manager-1");
    assertThat(revoked.consentAt()).isNotNull();
    assertThat(revoked.consentRevokedAt()).isNotNull();
    assertThat(revoked.revokedAt()).isNotNull();
    assertThat(revoked.revokedBy()).isEqualTo("manager-1");

    creators.clearReferenceMedia(org, created.id());
    var after = creators.find(org, created.id()).orElseThrow();
    assertThat(after.profilePhotoUrl()).isNull();
    assertThat(after.referenceMediaUrl()).isNull();
    assertThat(after.referenceMediaPath()).isNull();
    assertThat(after.consentText()).isEqualTo("I consent to likeness use for AI avatars.");
  }

  @Test
  void updateVoiceIdPersistsForReadyCreator() {
    String org = "org-creator-voice-" + System.nanoTime();
    var created =
        creators.create(
            org,
            "manager-1",
            "Presenter V",
            "https://example/photo.jpg",
            "https://example/ref.jpg",
            org + "/creators/ref.jpg",
            null,
            "en",
            "host",
            true,
            "I consent.");
    creators.markProvider(org, created.id(), "avatar-1", "ready", null);
    var updated = creators.updateVoiceId(org, created.id(), "voice-english-1");
    assertThat(updated.voiceId()).isEqualTo("voice-english-1");
    assertThat(updated.status()).isEqualTo("ready");
  }

  @Test
  void attachReferenceMediaUnblocksPendingCreator() {
    String org = "org-creator-attach-" + System.nanoTime();
    var created =
        creators.create(
            org,
            "manager-1",
            "Presenter B",
            null,
            null,
            null,
            null,
            "en",
            "host",
            true,
            "I consent.");
    assertThat(created.status()).isEqualTo("pending_provider");
    assertThat(created.referenceMediaUrl()).isNull();

    var attached =
        creators.attachReferenceMedia(
            org,
            created.id(),
            "https://example/photo.jpg",
            "https://example/ref.jpg",
            org + "/creators/ref.jpg");
    assertThat(attached.referenceMediaUrl()).isEqualTo("https://example/ref.jpg");
    assertThat(attached.profilePhotoUrl()).isEqualTo("https://example/photo.jpg");
    assertThat(attached.referenceMediaPath()).isEqualTo(org + "/creators/ref.jpg");
    assertThat(attached.status()).isEqualTo("pending_provider");
  }

  @Test
  void revokeIsOrgScoped() {
    String orgA = "org-a-" + System.nanoTime();
    String orgB = "org-b-" + System.nanoTime();
    var created =
        creators.create(
            orgA,
            "u1",
            "A",
            null,
            null,
            null,
            null,
            "en",
            null,
            true,
            "consent");
    assertThat(creators.find(orgB, created.id())).isEmpty();
  }
}
