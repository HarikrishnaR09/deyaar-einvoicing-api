package org.deyaar.einvoicing.marmin;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

public final class WebhookSignature {
    private WebhookSignature() {
    }

    public static boolean matches(String secret, byte[] body, String presented) {
        if (secret == null || secret.isBlank() || presented == null || presented.isBlank() || body == null) {
            return false;
        }
        String expected = Base64.getEncoder().encodeToString(hmac(secret, body));
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), presented.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] hmac(String secret, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(body);
        } catch (Exception exception) {
            throw new IllegalStateException("Webhook signature could not be created", exception);
        }
    }
}
