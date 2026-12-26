package com.leadorbit.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DataSourceConfigTest {

  @Test
  void normalizesPostgresUriAndAddsSslForAnyRegion() {
    var n =
        DataSourceConfig.normalize(
            "postgresql://postgres.stagingref123:secret@aws-0-eu-central-1.pooler.supabase.com:6543/postgres",
            "ignored",
            "ignored");
    assertTrue(n.jdbcUrl().startsWith("jdbc:postgresql://aws-0-eu-central-1.pooler.supabase.com:6543/postgres"));
    assertTrue(n.jdbcUrl().contains("sslmode=require"));
    assertTrue(n.jdbcUrl().contains("prepareThreshold=0"));
    assertEquals("postgres.stagingref123", n.username());
    assertEquals("secret", n.password());
  }

  @Test
  void acceptsExplicitJdbcUrlAndCredentialsWithoutRewritingRegion() {
    var n =
        DataSourceConfig.normalize(
            "jdbc:postgresql://aws-0-ap-northeast-1.pooler.supabase.com:6543/postgres?sslmode=require&prepareThreshold=0",
            "postgres.customref456",
            "pw-123");
    assertEquals(
        "jdbc:postgresql://aws-0-ap-northeast-1.pooler.supabase.com:6543/postgres?sslmode=require&prepareThreshold=0",
        n.jdbcUrl());
    assertEquals("postgres.customref456", n.username());
    assertEquals("pw-123", n.password());
  }

  @Test
  void failsFastWhenDatabaseUrlOrUsernameOrPasswordIsMissing() {
    assertThrows(
        IllegalStateException.class,
        () -> DataSourceConfig.normalize("", "postgres.ref123", "secret"));

    var missingUser =
        assertThrows(
            IllegalStateException.class,
            () ->
                DataSourceConfig.normalize(
                    "jdbc:postgresql://aws-0-ap-northeast-1.pooler.supabase.com:6543/postgres",
                    "",
                    "secret"));
    assertFalse(missingUser.getMessage().contains("kqmuxocbmtydkxdvmypy"));

    var barePoolerUser =
        assertThrows(
            IllegalStateException.class,
            () ->
                DataSourceConfig.normalize(
                    "jdbc:postgresql://aws-0-ap-northeast-1.pooler.supabase.com:6543/postgres",
                    "postgres",
                    "secret"));
    assertFalse(barePoolerUser.getMessage().contains("kqmuxocbmtydkxdvmypy"));

    assertThrows(
        IllegalStateException.class,
        () ->
            DataSourceConfig.normalize(
                "jdbc:postgresql://aws-0-ap-northeast-1.pooler.supabase.com:6543/postgres",
                "postgres.ref123",
                ""));
  }

  @Test
  void derivesProjectRefFromExplicitSupabaseUrlWhenProjectRefEnvIsUnset() {
    var db =
        DataSourceConfig.normalize(
            "jdbc:postgresql://aws-0-ap-northeast-1.pooler.supabase.com:6543/postgres",
            "postgres.stagingref123",
            "pw-123");

    // Empty SUPABASE_PROJECT_REF derives cleanly from explicit SUPABASE_URL (Render-safe)
    assertEquals(
        "stagingref123",
        DataSourceConfig.resolveAndValidateProjectRef(
            "https://stagingref123.supabase.co", "", db));

    // Custom domain SUPABASE_URL with empty SUPABASE_PROJECT_REF derives from pooler DATABASE_USERNAME
    assertEquals(
        "stagingref123",
        DataSourceConfig.resolveAndValidateProjectRef("https://auth.example.com", "", db));

    // Still fails fast if SUPABASE_URL is missing
    assertThrows(
        IllegalStateException.class,
        () -> DataSourceConfig.resolveAndValidateProjectRef("", "stagingref123", db));

    // Still fails fast if no ref can be determined at all
    var nonPoolerDb =
        DataSourceConfig.normalize(
            "jdbc:postgresql://localhost:5432/postgres", "postgres", "pw-123");
    assertThrows(
        IllegalStateException.class,
        () ->
            DataSourceConfig.resolveAndValidateProjectRef(
                "https://auth.example.com", "", nonPoolerDb));
  }

  @Test
  void failsFastWhenSupabaseUrlOrPoolerUsernameMismatchesProjectRef() {
    var stagingDb =
        DataSourceConfig.normalize(
            "jdbc:postgresql://aws-0-ap-northeast-1.pooler.supabase.com:6543/postgres",
            "postgres.stagingref123",
            "pw-123");
    assertEquals(
        "stagingref123",
        DataSourceConfig.resolveAndValidateProjectRef(
            "https://stagingref123.supabase.co", "stagingref123", stagingDb));

    // Mismatched SUPABASE_URL vs SUPABASE_PROJECT_REF
    assertThrows(
        IllegalStateException.class,
        () ->
            DataSourceConfig.resolveAndValidateProjectRef(
                "https://otherref999.supabase.co", "stagingref123", stagingDb));

    // Mismatched pooler DATABASE_USERNAME vs SUPABASE_PROJECT_REF (split-brain protection)
    var wrongDb =
        DataSourceConfig.normalize(
            "jdbc:postgresql://aws-0-ap-northeast-1.pooler.supabase.com:6543/postgres",
            "postgres.otherref999",
            "pw-123");
    assertThrows(
        IllegalStateException.class,
        () ->
            DataSourceConfig.resolveAndValidateProjectRef(
                "https://stagingref123.supabase.co", "stagingref123", wrongDb));

    // Mismatched pooler DATABASE_USERNAME vs derived SUPABASE_URL ref even when SUPABASE_PROJECT_REF is unset
    assertThrows(
        IllegalStateException.class,
        () ->
            DataSourceConfig.resolveAndValidateProjectRef(
                "https://stagingref123.supabase.co", "", wrongDb));
  }

  @Test
  void applicationYamlContainsNoHardcodedProductionSupabaseFallback() throws Exception {
    try (var in = getClass().getClassLoader().getResourceAsStream("application.yml")) {
      assertTrue(in != null, "application.yml must be on classpath");
      String content = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
      assertFalse(
          content.contains("kqmuxocbmtydkxdvmypy"),
          "application.yml must not hardcode production Supabase project ref");
    }
  }
}
