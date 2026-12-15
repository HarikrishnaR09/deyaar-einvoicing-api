package org.deyaar.einvoicing.marmin;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.deyaar.einvoicing.config.DeyaarProperties;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

@Component
public class MarminTokenClient {
    private final DeyaarProperties properties;
    private final ObjectMapper mapper;
    private final RestClient client;
    private String token;
    private Instant expiresAt = Instant.EPOCH;

    public MarminTokenClient(DeyaarProperties properties, ObjectMapper mapper) {
        this.properties = properties;
        this.mapper = mapper;
        this.client = MarminClient.timedClient();
    }

    public String token() {
        if (token != null && Instant.now().isBefore(expiresAt)) {
            return token;
        }
        DeyaarProperties.EinvoicingApi api = properties.getEinvoicingApi();
        String clientId = api.getClientId();
        String signature = signature(clientId, api.getClientSecret());
        String response = client.get()
                .uri(trim(api.getBaseUrl()) + "/auth/token?client_id=" + URLEncoder.encode(clientId, StandardCharsets.UTF_8))
                .header("X-HMAC-Signature", signature)
                .retrieve()
                .body(String.class);
        try {
            JsonNode node = mapper.readTree(response);
            token = node.path("token").asText(null);
            long expiresIn = node.path("expires_in").asLong(900);
            expiresAt = Instant.now().plusSeconds(Math.max(30, expiresIn - 30));
            if (token == null || token.isBlank()) {
                throw new IllegalStateException("Marmin auth response did not include a token");
            }
            return token;
        } catch (IllegalStateException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("Marmin auth response could not be read", exception);
        }
    }

    static String signature(String clientId, String clientSecret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(clientSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return Base64.getEncoder().encodeToString(mac.doFinal(clientId.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("Marmin client signature could not be created", exception);
        }
    }

    private String trim(String base) {
        if (base == null || base.isBlank()) {
            throw new IllegalStateException("deyaar.einvoicing-api.base-url is not set");
        }
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }
}
