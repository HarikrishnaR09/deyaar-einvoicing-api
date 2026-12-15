package org.deyaar.einvoicing.marmin;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MarminTokenClientTest {
    @Test
    void signatureIsHmacSha256OfTheClientId() throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("client-secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String expected = Base64.getEncoder().encodeToString(mac.doFinal("client-id".getBytes(StandardCharsets.UTF_8)));
        assertEquals(expected, MarminTokenClient.signature("client-id", "client-secret"));
    }
}
