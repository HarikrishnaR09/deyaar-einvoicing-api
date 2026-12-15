package org.deyaar.einvoicing.web;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import org.deyaar.einvoicing.document.MarminWebhookEventStore;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/marmin-webhook-events")
public class MarminWebhookEventController {
    private final MarminWebhookEventStore events;
    private final ObjectMapper mapper;

    public MarminWebhookEventController(MarminWebhookEventStore events, ObjectMapper mapper) {
        this.events = events;
        this.mapper = mapper;
    }

    @GetMapping
    public JsonNode list() {
        ObjectNode body = mapper.createObjectNode();
        body.set("events", events.list());
        return body;
    }

    @GetMapping("/{id}")
    public ObjectNode get(@PathVariable String id) {
        return events.find(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Webhook event not found"));
    }
}
