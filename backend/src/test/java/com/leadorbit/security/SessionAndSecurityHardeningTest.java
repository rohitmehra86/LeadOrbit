package com.leadorbit.security;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:lo_sec_hardening;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
      "leadorbit.api-auth-required=true",
      "leadorbit.auth.expose-dev-links=false",
    })
@AutoConfigureMockMvc
class SessionAndSecurityHardeningTest {

  @Autowired private MockMvc mvc;

  @Test
  void setsHttpOnlySessionCookieAuthenticatesAndRevokesOnLogout() throws Exception {
    MvcResult reg =
        mvc.perform(
                post("/api/v1/auth/register")
                    .header("X-Forwarded-Proto", "https")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {"email":"cookie.sec@example.com","password":"StrongPassword!2026","fullName":"Cookie Owner","organizationName":"Cookie Org"}
                        """))
            .andExpect(status().isOk())
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string("X-Frame-Options", "DENY"))
            .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
            .andExpect(header().string("Permissions-Policy", containsString("camera=()")))
            .andExpect(
                header()
                    .string("Strict-Transport-Security", "max-age=31536000; includeSubDomains"))
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
            .andReturn();

    List<String> setCookies = reg.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
    String sessionHeader =
        setCookies.stream()
            .filter(c -> c.startsWith(AuthCookieService.SESSION_COOKIE_NAME + "="))
            .findFirst()
            .orElse(null);
    assertNotNull(sessionHeader, "lo_session Set-Cookie must be present");
    assertTrue(sessionHeader.contains("HttpOnly"));
    assertTrue(sessionHeader.contains("SameSite=Lax"));
    assertTrue(sessionHeader.contains("Secure"));
    assertTrue(sessionHeader.contains("Path=/"));

    String cookieVal =
        sessionHeader.substring((AuthCookieService.SESSION_COOKIE_NAME + "=").length()).split(";", 2)[0];
    Cookie sessionCookie = new Cookie(AuthCookieService.SESSION_COOKIE_NAME, cookieVal);

    // Cookie-only /auth/me succeeds without Authorization header
    mvc.perform(get("/api/v1/auth/me").cookie(sessionCookie))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.user.email").value("cookie.sec@example.com"))
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));

    // Cookie-only logout revokes the session and expires lo_session
    MvcResult logoutRes =
        mvc.perform(
                post("/api/v1/auth/logout")
                    .header("Sec-Fetch-Site", "same-origin")
                    .cookie(sessionCookie))
            .andExpect(status().isOk())
            .andReturn();
    String cleared =
        logoutRes.getResponse().getHeaders(HttpHeaders.SET_COOKIE).stream()
            .filter(c -> c.startsWith(AuthCookieService.SESSION_COOKIE_NAME + "="))
            .findFirst()
            .orElse("");
    assertTrue(cleared.contains("Max-Age=0"), "Logout must expire lo_session cookie");

    // Replaying the revoked cookie and unauthenticated /me must both fail with 401
    mvc.perform(get("/api/v1/auth/me").cookie(sessionCookie)).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/v1/auth/me")).andExpect(status().isUnauthorized());
  }

  @Test
  void blocksCrossSiteStateChangingRequestsWhileAllowingSameOriginAndWebhooks() throws Exception {
    mvc.perform(
            post("/api/v1/auth/logout")
                .header("Sec-Fetch-Site", "cross-site"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.detail").value(containsString("Cross-site")));

    mvc.perform(
            post("/api/v1/orgs/org-1/invitations")
                .header("Sec-Fetch-Site", "same-site")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"x@example.com\",\"role\":\"analyst\"}"))
        .andExpect(status().isForbidden());

    // same-origin and none pass the filter (and proceed to normal controller/auth handling)
    mvc.perform(post("/api/v1/auth/logout").header("Sec-Fetch-Site", "same-origin"))
        .andExpect(status().isOk());
    mvc.perform(post("/api/v1/auth/logout").header("Sec-Fetch-Site", "none"))
        .andExpect(status().isOk());

    // Missing Sec-Fetch-Site (API clients / curl) passes
    mvc.perform(post("/api/v1/auth/logout")).andExpect(status().isOk());

    // GET requests with cross-site are not blocked by write-protection filter and default OAuth/SSO flags to false
    mvc.perform(get("/api/v1/auth/providers").header("Sec-Fetch-Site", "cross-site"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.google").value(false))
        .andExpect(jsonPath("$.facebook").value(false))
        .andExpect(jsonPath("$.sso").value(false));

    // External webhook endpoints are exempt from Sec-Fetch-Site write blocking
    mvc.perform(
            post("/api/v1/webhooks/heygen")
                .header("Sec-Fetch-Site", "cross-site")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(result -> assertTrue(result.getResponse().getStatus() != 403 || !result.getResponse().getContentAsString().contains("Cross-site")));
  }
}
