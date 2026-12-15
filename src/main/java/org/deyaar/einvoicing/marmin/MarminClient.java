package org.deyaar.einvoicing.marmin;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import org.deyaar.einvoicing.config.DeyaarProperties;
import org.deyaar.einvoicing.document.DocumentFamily;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;

@Component
public class MarminClient {
    private final DeyaarProperties properties;
    private final MarminTokenClient tokens;
    private final ObjectMapper mapper;
    private final RestClient client;

    public MarminClient(DeyaarProperties properties, MarminTokenClient tokens, ObjectMapper mapper) {
        this.properties = properties;
        this.tokens = tokens;
        this.mapper = mapper;
        this.client = timedClient();
    }

    public MarminResult create(DocumentFamily family, String profileId, JsonNode body) {
        return send(family, profileId, null, body);
    }

    public MarminResult resubmit(DocumentFamily family, String profileId, String uuid, JsonNode body) {
        return send(family, profileId, uuid, body);
    }

    private MarminResult send(DocumentFamily family, String profileId, String uuid, JsonNode body) {
        String base = properties.getEinvoicingApi().getBaseUrl();
        if (base == null || base.isBlank() || profileId == null || profileId.isBlank()) {
            return MarminResult.notSent();
        }
        ObjectNode outbound = (ObjectNode) body.deepCopy();
        forMarmin(outbound);
        String token = tokens.token();
        try {
            RestClient.RequestBodySpec request = uuid == null
                    ? client.post().uri(trim(base) + family.marminPath() + profileId)
                    : client.put().uri(trim(base) + family.marminPath() + uuid + "/" + profileId);
            String response = request
                    .contentType(MediaType.APPLICATION_JSON)
                    .headers(headers -> {
                        if (token != null && !token.isBlank()) {
                            headers.setBearerAuth(token);
                        }
                    })
                    .body(mapper.writeValueAsString(outbound))
                    .retrieve()
                    .body(String.class);
            return MarminResult.created(response);
        } catch (org.springframework.web.client.RestClientResponseException exception) {
            return MarminResult.failed(exception.getStatusCode().value(), exception.getResponseBodyAsString());
        } catch (Exception exception) {
            return MarminResult.failed(502, exception.getMessage());
        }
    }

    public JsonNode fetch(String url) throws Exception {
        String token = tokens.token();
        String response = client.get()
                .uri(url)
                .headers(headers -> {
                    if (token != null && !token.isBlank()) {
                        headers.setBearerAuth(token);
                    }
                })
                .retrieve()
                .body(String.class);
        return mapper.readTree(response);
    }

    static void forMarmin(ObjectNode outbound) {
        outbound.remove("supplier_erp_id");
        outbound.remove("legal_entity_erp_id");
        outbound.remove("customer_erp_id");
        JsonNode means = outbound.get("payment_means");
        if (means instanceof ObjectNode one) {
            paymentIdsAsList(one);
        } else if (means != null && means.isArray()) {
            for (JsonNode item : means) {
                if (item instanceof ObjectNode one) {
                    paymentIdsAsList(one);
                }
            }
        }
    }

    private static void paymentIdsAsList(ObjectNode means) {
        JsonNode paymentId = means.get("payment_id");
        if (paymentId != null && paymentId.isTextual()) {
            means.putArray("payment_id").add(paymentId.asText());
        }
    }

    static RestClient timedClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(20));
        return RestClient.builder().requestFactory(factory).build();
    }

    private String trim(String base) {
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    public record MarminResult(boolean skipped, boolean accepted, int status, String body, String documentId) {
        public static MarminResult notSent() {
            return new MarminResult(true, false, 0, null, null);
        }

        public static MarminResult created(String body) {
            return new MarminResult(false, true, 201, body, readId(body));
        }

        public static MarminResult failed(int status, String body) {
            return new MarminResult(false, false, status, body == null ? "" : body, null);
        }

        private static String readId(String body) {
            if (body == null || body.isBlank()) {
                return null;
            }
            try {
                JsonNode node = new ObjectMapper().readTree(body);
                if (node.hasNonNull("uuid")) {
                    return node.get("uuid").asText();
                }
                if (node.hasNonNull("id")) {
                    return node.get("id").asText();
                }
            } catch (Exception ignored) {
                return null;
            }
            return null;
        }
    }
}
