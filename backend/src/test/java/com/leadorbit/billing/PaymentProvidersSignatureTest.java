package com.leadorbit.billing;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

class PaymentProvidersSignatureTest {

  @Test
  void razorpaySignatureValidates() throws Exception {
    PaymentProviders payments =
        new PaymentProviders(
            new ObjectMapper(),
            "rzp_test",
            "secret",
            "whsec_test",
            "",
            "",
            "http://127.0.0.1:34127");
    String body = "{\"event\":\"payment.captured\"}";
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec("whsec_test".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    String sig = HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
    assertTrue(payments.verifyRazorpaySignature(body, sig));
    assertFalse(payments.verifyRazorpaySignature(body, "deadbeef"));
  }

  @Test
  void stripeSignatureValidates() throws Exception {
    PaymentProviders payments =
        new PaymentProviders(
            new ObjectMapper(),
            "",
            "",
            "",
            "sk_test",
            "whsec_stripe",
            "http://127.0.0.1:34127");
    String body = "{\"type\":\"checkout.session.completed\"}";
    String timestamp = "1700000000";
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec("whsec_stripe".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    String v1 =
        HexFormat.of()
            .formatHex(mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8)));
    String header = "t=" + timestamp + ",v1=" + v1;
    assertTrue(payments.verifyStripeSignature(body, header));
    assertFalse(payments.verifyStripeSignature(body, "t=" + timestamp + ",v1=bad"));
  }
}
