package com.leadorbit.store;

import static org.junit.jupiter.api.Assertions.*;

import com.leadorbit.security.TokenCrypto;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(
    properties = {
      "leadorbit.api-auth-required=true",
      "leadorbit.token-encryption-key=unit-test-encryption-key-32bytes!!",
      "spring.datasource.url=jdbc:h2:mem:lo_meta_decrypt;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH"
    })
class MetaConnectionDecryptRecoveryTest {

  @Autowired MetaConnectionStore connections;
  @Autowired TokenCrypto crypto;
  @Autowired JdbcTemplate jdbc;
  @Autowired MockMvc mvc;

  String orgId = "org-decrypt-1";

  @BeforeEach
  void seedEncryptedRowWithForeignKey() {
    jdbc.update("DELETE FROM lo_meta_connections WHERE org_id = ?", orgId);
    // Seal with a different key material than the running TokenCrypto.
    TokenCrypto other = new TokenCrypto("completely-different-key-material-xx", "fallback");
    String sealed = other.encrypt("EAAB-foreign-key-token");
    jdbc.update(
        """
        INSERT INTO lo_meta_connections
          (org_id, access_token, ad_account_id, page_id, token_kind, updated_at)
        VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP)
        """,
        orgId,
        sealed,
        "act_1",
        "page_1",
        "long_lived");
  }

  @Test
  void toPublicSurvivesWrongEncryptionKey() {
    var pub = connections.toPublic(orgId);
    assertTrue(pub.tokenUnreadable());
    assertFalse(pub.connected());
    assertEquals("act_1", pub.adAccountId());
    assertEquals("page_1", pub.pageId());
  }

  @Test
  void findSecretsStillFailsLoudlyForOperationalUse() {
    assertThrows(IllegalStateException.class, () -> connections.findSecrets(orgId).orElseThrow());
  }

  @Test
  void disconnectClearsUnreadableRow() {
    connections.disconnect(orgId);
    assertFalse(connections.hasConnection(orgId));
    assertFalse(connections.toPublic(orgId).tokenUnreadable());
  }

  @Test
  void readableRowIsConnected() {
    jdbc.update("DELETE FROM lo_meta_connections WHERE org_id = ?", orgId);
    connections.upsert(
        new MetaConnectionStore.Connection(
            orgId,
            "EAAB-ok",
            "act_2",
            "page_2",
            null,
            null,
            Instant.now().plusSeconds(3600),
            null,
            null,
            null,
            null,
            "u1",
            "long_lived",
            null,
            null,
            null,
            null));
    var pub = connections.toPublic(orgId);
    assertTrue(pub.connected());
    assertFalse(pub.tokenUnreadable());
  }
}
