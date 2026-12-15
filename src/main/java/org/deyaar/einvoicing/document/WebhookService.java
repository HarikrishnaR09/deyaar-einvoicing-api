package org.deyaar.einvoicing.document;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.deyaar.einvoicing.config.DeyaarProperties;
import org.deyaar.einvoicing.marmin.MarminClient;
import org.deyaar.einvoicing.marmin.WebhookSignature;
import org.deyaar.einvoicing.oracle.DocumentRejectedException;
import org.deyaar.einvoicing.oracle.OracleDocumentStore;
import org.deyaar.einvoicing.web.MasterNotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class WebhookService {
    private final DeyaarProperties properties;
    private final MarminClient marmin;
    private final OracleDocumentStore store;
    private final ObjectMapper mapper;

    public WebhookService(
            DeyaarProperties properties,
            MarminClient marmin,
            OracleDocumentStore store,
            ObjectMapper mapper
    ) {
        this.properties = properties;
        this.marmin = marmin;
        this.store = store;
        this.mapper = mapper;
    }

    public Map<String, String> receive(byte[] body, String signature) throws Exception {
        String secret = properties.getEinvoicingApi().getWebhookSecret();
        if (secret == null || secret.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Webhook secret is not set");
        }
        if (!WebhookSignature.matches(secret, body, signature)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid webhook signature");
        }
        JsonNode event = mapper.readTree(body);
        String type = event.path("event_type").asText("");
        String url = event.path("resource_url").asText(null);
        if (url == null || url.isBlank()) {
            return result("rejected", "resource_url is mandatory");
        }
        try {
            JsonNode document = marmin.fetch(url);
            if ("purchase.invoice.create".equals(type) || "purchase.invoice.update".equals(type)) {
                store.saveReceivedPurchase(document);
                return result("stored", null);
            }
            return result("ignored", "Unsupported event " + type);
        } catch (MasterNotFoundException exception) {
            return result("rejected", exception.getMasterNotFound().toString());
        } catch (DocumentRejectedException exception) {
            return result("rejected", exception.getMessage());
        }
    }

    private Map<String, String> result(String status, String error) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("status", status);
        if (error != null) {
            body.put("error", error);
        }
        return body;
    }
}
