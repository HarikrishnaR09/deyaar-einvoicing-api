package org.deyaar.einvoicing.marmin;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebhookSignatureTest {
    @Test
    void acceptsTheHmacOfTheRawBody() throws Exception {
        byte[] body = "{\"event_type\":\"purchase.invoice.create\"}".getBytes(StandardCharsets.UTF_8);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("webhook-secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = Base64.getEncoder().encodeToString(mac.doFinal(body));
        assertTrue(WebhookSignature.matches("webhook-secret", body, signature));
        assertFalse(WebhookSignature.matches("webhook-secret", body, signature + "x"));
    }
}
