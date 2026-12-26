package com.leadorbit.config;

import com.zaxxer.hikari.HikariDataSource;
import java.net.URI;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * Normalizes DATABASE_URL for Render + Supabase and fails fast if target environment
 * configuration is omitted (never falls back to a hardcoded production project ref).
 *
 * <p>Render free (and many IPv4-only hosts) cannot reach {@code db.&lt;ref&gt;.supabase.co}
 * (IPv6-only). Always prefer the target project's regional transaction pooler on port 6543.
 */
@Configuration
@Profile("supabase")
public class DataSourceConfig {

  private static final Logger log = LoggerFactory.getLogger(DataSourceConfig.class);
  private static final Pattern DIRECT_DB =
      Pattern.compile(
          "(?:jdbc:)?postgresql://db\\.([a-z0-9]+)\\.supabase\\.co(?::\\d+)?(/[^?]*)?",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern SUPABASE_HOST_REF =
      Pattern.compile("^([a-z0-9]+)\\.supabase\\.co$", Pattern.CASE_INSENSITIVE);

  @Bean
  DataSource dataSource(
      @Value("${DATABASE_URL:${spring.datasource.url:}}") String rawUrl,
      @Value("${DATABASE_USERNAME:${spring.datasource.username:}}") String username,
      @Value("${DATABASE_PASSWORD:${spring.datasource.password:}}") String password,
      @Value("${leadorbit.supabase.url:}") String supabaseUrl,
      @Value("${leadorbit.supabase.project-ref:}") String supabaseProjectRef) {
    validateSupabaseUrl(supabaseUrl);
    Normalized n = normalize(rawUrl, username, password);
    String effectiveRef = resolveAndValidateProjectRef(supabaseUrl, supabaseProjectRef, n);
    log.info(
        "Supabase JDBC projectRef={} host={} user={} passwordSet={}. Fix Render → Environment if JDBC fails.",
        effectiveRef,
        hostOf(n.jdbcUrl()),
        n.username(),
        n.password() != null && !n.password().isBlank());

    HikariDataSource ds = new HikariDataSource();
    ds.setJdbcUrl(n.jdbcUrl());
    ds.setUsername(n.username());
    ds.setPassword(n.password());
    ds.setDriverClassName("org.postgresql.Driver");
    ds.setMaximumPoolSize(3);
    // Keep one warm connection — minIdle=0 made every post-sleep login wait ~15–20s
    // for a new Supabase pooler TCP+SSL handshake, racing the browser API timeout.
    ds.setMinimumIdle(1);
    ds.setConnectionTimeout(20_000);
    // Don't block Spring boot if Supabase is slow/unreachable (Render free cold start).
    ds.setInitializationFailTimeout(-1);
    ds.setValidationTimeout(5_000);
    ds.setKeepaliveTime(30_000);
    ds.setIdleTimeout(240_000);
    ds.setMaxLifetime(480_000);
    return ds;
  }

  static void validateSupabaseUrl(String supabaseUrl) {
    if (supabaseUrl == null || supabaseUrl.isBlank()) {
      throw new IllegalStateException(
          "SUPABASE_URL is empty under the 'supabase' profile. Set SUPABASE_URL explicitly for this environment.");
    }
  }

  /**
   * Resolves the effective Supabase project ref from SUPABASE_PROJECT_REF, or derives it from the
   * explicitly configured SUPABASE_URL ({@code https://<ref>.supabase.co}) or pooler
   * DATABASE_USERNAME ({@code postgres.<ref>}). Fails fast if no ref can be determined or if any
   * provided refs disagree (preventing split-brain Auth vs DB configuration).
   */
  static String resolveAndValidateProjectRef(
      String supabaseUrl, String supabaseProjectRef, Normalized normalized) {
    validateSupabaseUrl(supabaseUrl);

    String urlRef = null;
    try {
      String host = URI.create(supabaseUrl.trim()).getHost();
      if (host != null) {
        Matcher m = SUPABASE_HOST_REF.matcher(host);
        if (m.matches()) {
          urlRef = m.group(1).toLowerCase();
        }
      }
    } catch (IllegalArgumentException e) {
      throw new IllegalStateException("Invalid SUPABASE_URL: " + e.getMessage(), e);
    }

    String dbRef = null;
    if (normalized.jdbcUrl().contains("pooler.supabase.com")) {
      int dot = normalized.username().indexOf('.');
      if (dot > 0 && dot < normalized.username().length() - 1) {
        dbRef = normalized.username().substring(dot + 1).trim().toLowerCase();
      }
    }

    String explicitRef =
        supabaseProjectRef == null || supabaseProjectRef.isBlank()
            ? null
            : supabaseProjectRef.trim().toLowerCase();

    String effectiveRef =
        explicitRef != null ? explicitRef : (urlRef != null ? urlRef : dbRef);
    if (effectiveRef == null || effectiveRef.isBlank()) {
      throw new IllegalStateException(
          "SUPABASE_PROJECT_REF is empty and could not be derived from SUPABASE_URL or pooler DATABASE_USERNAME. Set SUPABASE_PROJECT_REF explicitly.");
    }

    if (urlRef != null && !urlRef.equalsIgnoreCase(effectiveRef)) {
      throw new IllegalStateException(
          "SUPABASE_URL project ref does not match SUPABASE_PROJECT_REF. Refusing to boot with split-brain Supabase configuration.");
    }
    if (dbRef != null && !dbRef.equalsIgnoreCase(effectiveRef)) {
      throw new IllegalStateException(
          "DATABASE_USERNAME project ref does not match Supabase project ref. Refusing to boot with split-brain database configuration.");
    }
    return effectiveRef;
  }

  record Normalized(String jdbcUrl, String username, String password) {}

  static Normalized normalize(String rawUrl, String username, String password) {
    if (rawUrl == null || rawUrl.isBlank()) {
      throw new IllegalStateException(
          "DATABASE_URL is empty. Set DATABASE_URL to the target environment's Supabase pooler JDBC URL.");
    }
    String url = rawUrl.trim();
    String user = username == null ? "" : username.trim();
    String pass = password == null ? "" : password;

    Matcher direct = DIRECT_DB.matcher(url);
    if (direct.find()) {
      log.warn(
          "DATABASE_URL uses IPv6-only host db.{}.supabase.co — Render free requires the target project's regional pooler.supabase.com:6543 URL.",
          direct.group(1));
    }

    if (url.startsWith("postgres://") || url.startsWith("postgresql://")) {
      try {
        URI uri = URI.create(url);
        String userInfo = uri.getUserInfo();
        if (userInfo != null && !userInfo.isBlank()) {
          String[] parts = userInfo.split(":", 2);
          user = parts[0];
          if (parts.length > 1) {
            pass = parts[1];
          }
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
          throw new IllegalStateException("DATABASE_URL is missing a host.");
        }
        int port = uri.getPort() > 0 ? uri.getPort() : 5432;
        String path = uri.getPath() == null || uri.getPath().isBlank() ? "/postgres" : uri.getPath();
        String query = uri.getQuery();
        StringBuilder jdbc = new StringBuilder("jdbc:postgresql://");
        jdbc.append(host).append(':').append(port).append(path);
        if (query == null || query.isBlank()) {
          jdbc.append("?sslmode=require");
        } else {
          jdbc.append('?').append(query);
          if (!query.contains("sslmode=")) {
            jdbc.append("&sslmode=require");
          }
        }
        url = jdbc.toString();
      } catch (IllegalStateException e) {
        throw e;
      } catch (Exception e) {
        throw new IllegalStateException("Invalid DATABASE_URL: " + e.getMessage(), e);
      }
    }

    if (!url.startsWith("jdbc:")) {
      url = "jdbc:postgresql://" + url.replaceFirst("^/+", "");
    }
    if (!url.contains("sslmode=")) {
      url = url + (url.contains("?") ? "&" : "?") + "sslmode=require";
    }
    // PgBouncer transaction pooler + Spring / JDBC prepared statements
    if (url.contains("pooler.supabase.com") && !url.contains("prepareThreshold=")) {
      url = url + (url.contains("?") ? "&" : "?") + "prepareThreshold=0";
    }
    if (user.isBlank()) {
      throw new IllegalStateException(
          "DATABASE_USERNAME is empty. Set DATABASE_USERNAME=postgres.<project-ref> for the target Supabase project.");
    }
    // Pooler requires username postgres.<project-ref>, never bare "postgres" or a hardcoded fallback
    if (url.contains("pooler.supabase.com") && "postgres".equalsIgnoreCase(user)) {
      throw new IllegalStateException(
          "DATABASE_USERNAME must be postgres.<project-ref> when using pooler.supabase.com (got bare 'postgres').");
    }
    if (pass.isBlank()) {
      throw new IllegalStateException(
          "DATABASE_PASSWORD is empty. Set it from the target Supabase project's Database settings.");
    }
    return new Normalized(url, user, pass);
  }

  private static String hostOf(String jdbcUrl) {
    try {
      String without = jdbcUrl.replaceFirst("^jdbc:postgresql://", "");
      return without.split("[/?]", 2)[0];
    } catch (Exception e) {
      return "(unknown)";
    }
  }
}
