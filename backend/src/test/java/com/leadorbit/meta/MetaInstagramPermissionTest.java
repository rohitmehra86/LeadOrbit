package com.leadorbit.meta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class MetaInstagramPermissionTest {

  @Test
  void requiredPermissionsIncludeInstagramBasic() {
    assertTrue(MetaOAuthService.REQUIRED_PERMISSIONS.contains("instagram_basic"));
  }

  @Test
  void missingGrantExplainsLoginConfigFix() {
    String msg =
        MetaOAuthService.instagramLookupProblem(
            Set.of("ads_management", "pages_show_list"), "Meta 123: (#10) permission denied");
    assertTrue(msg.contains("instagram_basic"));
    assertTrue(msg.contains("Facebook Login for Business"));
  }

  @Test
  void grantedPermissionKeepsGraphError() {
    assertEquals(
        "Meta 123: boom",
        MetaOAuthService.instagramLookupProblem(Set.of("instagram_basic"), "Meta 123: boom"));
  }

  @Test
  void grantedAndNoErrorMeansGenuinelyNotLinked() {
    assertNull(MetaOAuthService.instagramLookupProblem(Set.of("instagram_basic"), null));
  }

  @Test
  void unknownScopesFallBackToGraphError() {
    assertNull(MetaOAuthService.instagramLookupProblem(Set.of(), null));
    assertEquals("err", MetaOAuthService.instagramLookupProblem(Set.of(), "err"));
  }
}
