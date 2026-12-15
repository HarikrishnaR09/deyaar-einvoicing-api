package org.deyaar.einvoicing.marmin;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarminClientTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void paymentIdStringIsSentAsAList() throws Exception {
        ObjectNode body = (ObjectNode) mapper.readTree("""
                {"supplier_erp_id":"sup-1","customer_erp_id":"cust-1","payment_means":[{"payment_means_code":"30","payment_id":"PMT-1001"}]}
                """);
        MarminClient.forMarmin(body);
        assertFalse(body.has("supplier_erp_id"));
        assertFalse(body.has("customer_erp_id"));
        assertTrue(body.path("payment_means").get(0).path("payment_id").isArray());
        assertEquals("PMT-1001", body.path("payment_means").get(0).path("payment_id").get(0).asText());
    }

    @Test
    void paymentIdListIsLeftAsAList() throws Exception {
        ObjectNode body = (ObjectNode) mapper.readTree("""
                {"payment_means":{"payment_means_code":"30","payment_id":["PMT-1001"]}}
                """);
        MarminClient.forMarmin(body);
        assertEquals("PMT-1001", body.path("payment_means").path("payment_id").get(0).asText());
    }
}
