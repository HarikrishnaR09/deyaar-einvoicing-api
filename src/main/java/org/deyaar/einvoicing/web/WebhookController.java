package org.deyaar.einvoicing.web;

import jakarta.servlet.http.HttpServletRequest;
import org.deyaar.einvoicing.document.WebhookService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/webhooks")
public class WebhookController {
    private final WebhookService webhooks;

    public WebhookController(WebhookService webhooks) {
        this.webhooks = webhooks;
    }

    @PostMapping("/marmin")
    public ResponseEntity<Map<String, String>> marmin(HttpServletRequest request) throws Exception {
        byte[] body = request.getInputStream().readAllBytes();
        Map<String, String> result = webhooks.receive(body, request.getHeader("X-HMAC-Signature"));
        String status = result.get("status");
        if ("stored".equals(status) || "updated".equals(status) || "ignored".equals(status)) {
            return ResponseEntity.ok(result);
        }
        return ResponseEntity.internalServerError().body(result);
    }
}
