package org.deyaar.einvoicing.document;

import org.junit.jupiter.api.Test;
import org.marmin.core.contracts.SalesInvoiceRequest;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MarminRequestReadTest {
    @Test
    void readsErpFieldsAndASinglePaymentId() throws Exception {
        ObjectMapper jackson3 = new ObjectMapper();
        JsonNode body = jackson3.readTree("""
                {
                  "document_number": "INV-1",
                  "profile_execution_id": "00000000",
                  "issue_date": "2026-07-09",
                  "document_currency_code": "AED",
                  "invoice_type_code": "380",
                  "customer_erp_id": "cust-1",
                  "payment_means": [{"payment_means_code": "1", "payment_id": "PMT-1001"}],
                  "accounting_customer_party": {
                    "party_name": "Buyer",
                    "name": "Buyer contact",
                    "postal_address": {
                      "street_name": "1 Road",
                      "city_name": "Dubai",
                      "country_subentity": "DU",
                      "country": "AE",
                      "country_code": "AE"
                    }
                  },
                  "document_lines": [{
                    "quantity": 1,
                    "unit_code": "EA",
                    "name": "Service",
                    "description": "Consulting",
                    "price": {"base_amount": 100},
                    "classified_tax_category": {"id": "S", "percent": 5}
                  }]
                }
                """);
        SalesInvoiceRequest request = MarminDocumentRules.marminReader(new Jackson2ObjectMapperBuilder().build())
                .readValue(jackson3.writeValueAsString(body), SalesInvoiceRequest.class);
        assertEquals("380", request.getInvoiceTypeCode());
        assertEquals("INV-1", request.getDocumentNumber());
        assertEquals("PMT-1001", request.getPaymentMeans().get(0).paymentId().get(0));
        assertEquals("Buyer", request.getAccountingCustomerParty().partyName());
    }
}
