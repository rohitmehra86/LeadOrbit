package com.leadorbit.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leadorbit.store.UserStore;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest
@ActiveProfiles("local")
@TestPropertySource(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:lo_auth_link_test;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
      "leadorbit.api-auth-required=true"
    })
class SupabaseIdentityLinkTest {

  @Autowired UserStore users;
  @Autowired SupabaseIdentityService identity;
  @Autowired PasswordEncoder encoder;

  @Test
  void existingUserKeepsOrganizationWhenLinkedToSupabaseAuth() {
    String email = "link-" + System.nanoTime() + "@example.com";
    var user = users.create(email, encoder.encode("password123"), "Existing Owner");
    String orgId = users.createOrg("Existing Org");
    users.addMember(orgId, user.id(), "owner");

    String authUserId = UUID.randomUUID().toString();
    var linked =
        identity.linkOrCreate(
            new SupabaseAuthClient.AuthUser(
                authUserId, email, "Existing Owner", "", true, false, "aal1"),
            null);

    assertEquals(user.id(), linked.id());
    assertEquals(authUserId, users.authUserId(user.id()).orElseThrow());
    assertEquals(1, users.listMemberships(user.id()).size());
    assertEquals(orgId, users.listMemberships(user.id()).get(0).orgId());
    assertTrue(users.isMember(orgId, user.id()));
  }

  @Test
  void newSupabaseUserGetsOneLeadOrbitProfile() {
    String email = "new-" + System.nanoTime() + "@example.com";
    String authUserId = UUID.randomUUID().toString();
    var created =
        identity.linkOrCreate(
            new SupabaseAuthClient.AuthUser(authUserId, email, "New User", "", true, false, "aal1"),
            "New User");
    var again =
        identity.linkOrCreate(
            new SupabaseAuthClient.AuthUser(authUserId, email, "New User", "", true, false, "aal1"),
            "New User");
    assertEquals(created.id(), again.id());
    assertEquals(authUserId, users.authUserId(created.id()).orElseThrow());
  }
}
