package com.leadorbit.meta;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.leadorbit.config.MetaProperties;
import org.junit.jupiter.api.Test;

class MetaDemoSupportTest {

  @Test
  void demoTokenDetection() {
    assertTrue(MetaDemoSupport.isDemoToken(MetaDemoSupport.DEMO_TOKEN));
    assertFalse(MetaDemoSupport.isDemoToken("EAAB...live"));
    assertFalse(MetaDemoSupport.isDemoToken(null));
  }

  @Test
  void demoConnectOnlyWhenEnabledAndAppMissing() {
    MetaProperties demo =
        new MetaProperties("", "", "", "", "", false, true, "", "", "", "", "");
    assertTrue(demo.demoConnectEnabled());

    MetaProperties live =
        new MetaProperties("123", "secret", "cfg", "", "", false, true, "", "", "", "", "");
    assertFalse(live.demoConnectEnabled());

    MetaProperties off =
        new MetaProperties("", "", "", "", "", false, false, "", "", "", "", "");
    assertFalse(off.demoConnectEnabled());
  }
}
