package org.deyaar.einvoicing.document;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.deyaar.einvoicing.marmin.MarminClient;
import org.deyaar.einvoicing.marmin.MarminTokenClient;
import org.deyaar.einvoicing.oracle.DocumentStore;
import org.deyaar.einvoicing.oracle.SaveResult;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DocumentServiceTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void failedMarminCallLeavesTheOracleDocumentAndRecordsFailure() throws Exception {
        RecordingStore store = new RecordingStore();
        JsonNode[] seen = new JsonNode[1];
        String marminError = "{\"errors\":{\"accounting_supplier_party\":\"For invoice type code 380, billed-by VAT number is mandatory\"}}";
        DocumentService service = new DocumentService(
                store,
                new MarminClient(properties("", ""), new MarminTokenClient(properties("", ""), mapper), mapper) {
                    @Override
                    public MarminResult create(DocumentFamily family, String profileId, JsonNode body) {
                        seen[0] = body;
                        return MarminResult.failed(400, marminError);
                    }
                },
                mapper
        );
        ResponseEntity<?> response = service.create(DocumentFamily.SALES_INVOICE, "le-1", invoice());
        assertEquals("100000000000003", seen[0].path("accounting_supplier_party").path("party_tax_scheme").path("company_id").asText());
        assertEquals(400, response.getStatusCode().value());
        assertEquals(marminError, new String((byte[]) response.getBody(), java.nio.charset.StandardCharsets.UTF_8));
        assertEquals("doc-1", store.documentId);
        assertEquals("Failed", store.status);
        assertEquals(marminError, store.errors);
    }

    @Test
    void missingMarminProfileLeavesTheDocumentPending() throws Exception {
        RecordingStore store = new RecordingStore();
        store.profileId = null;
        DocumentService service = new DocumentService(
                store,
                new MarminClient(properties("", ""), new MarminTokenClient(properties("", ""), mapper), mapper),
                mapper
        );
        ResponseEntity<?> response = service.create(DocumentFamily.SALES_INVOICE, "le-1", invoice());
        assertEquals(201, response.getStatusCode().value());
        assertEquals("Pending", ((JsonNode) response.getBody()).get("submission_status").asText());
        assertEquals(null, store.status);
    }

    @Test
    void submitPendingReportsEachPosting() throws Exception {
        RecordingStore store = new RecordingStore();
        tools.jackson.databind.node.ObjectNode pendingBody = (tools.jackson.databind.node.ObjectNode) invoice();
        pendingBody.set("accounting_customer_party", store.customerParty("le-1", pendingBody));
        store.pending = java.util.List.of(new org.deyaar.einvoicing.oracle.PendingDocument(
                DocumentFamily.SALES_INVOICE,
                "doc-1",
                "le-1",
                "INV-1",
                "profile-1",
                pendingBody
        ));
        DocumentService service = new DocumentService(
                store,
                new MarminClient(properties("", ""), new MarminTokenClient(properties("", ""), mapper), mapper) {
                    @Override
                    public MarminResult create(DocumentFamily family, String profileId, JsonNode body) {
                        return MarminResult.created("{\"id\":\"marmin-1\"}");
                    }
                },
                mapper
        );
        ResponseEntity<JsonNode> response = service.submitPending();
        assertEquals(200, response.getStatusCode().value());
        assertEquals("Success", response.getBody().path("postings").get(0).path("submission_status").asText());
        assertEquals("INV-1", response.getBody().path("postings").get(0).path("document_number").asText());
        assertEquals("Success", store.status);
    }

    @Test
    void listsPurchaseInvoicesForTheLegalEntity() {
        DocumentService service = new DocumentService(
                new RecordingStore(),
                new MarminClient(properties("", ""), new MarminTokenClient(properties("", ""), mapper), mapper),
                mapper
        );
        JsonNode response = service.listPurchaseInvoices("le-1");
        assertEquals("PINV-1", response.path("purchase_invoices").get(0).path("document_number").asText());
    }

    @Test
    void submitPendingReturnsTheMarminErrorStatus() throws Exception {
        RecordingStore store = new RecordingStore();
        store.pending = java.util.List.of(new org.deyaar.einvoicing.oracle.PendingDocument(
                DocumentFamily.SALES_INVOICE,
                "doc-1",
                "le-1",
                "EX-ALL-SCENARIO",
                "profile-1",
                invoice()
        ));
        String marminError = "{\"errors\":{\"tax_currency_code\":\"Tax currency code is required for non AED documents\"}}";
        DocumentService service = new DocumentService(
                store,
                new MarminClient(properties("", ""), new MarminTokenClient(properties("", ""), mapper), mapper) {
                    @Override
                    public MarminResult create(DocumentFamily family, String profileId, JsonNode body) {
                        return MarminResult.failed(400, marminError);
                    }
                },
                mapper
        );
        ResponseEntity<JsonNode> response = service.submitPending();
        assertEquals(400, response.getStatusCode().value());
        assertEquals("Failed", response.getBody().path("postings").get(0).path("submission_status").asText());
        assertEquals(marminError, response.getBody().path("postings").get(0).path("error").asText());
    }

    private JsonNode invoice() throws Exception {
        return mapper.readTree("""
                {
                  "document_number": "INV-1",
                  "profile_execution_id": "00000000",
                  "issue_date": "2026-07-09",
                  "document_currency_code": "AED",
                  "invoice_type_code": "380",
                  "customer_erp_id": "cust-1",
                  "payment_means": [{"payment_means_code": "1"}],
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
    }

    private org.deyaar.einvoicing.config.DeyaarProperties properties(String base, String ignored) {
        org.deyaar.einvoicing.config.DeyaarProperties properties = new org.deyaar.einvoicing.config.DeyaarProperties();
        properties.getEinvoicingApi().setBaseUrl(base);
        return properties;
    }

    private static class RecordingStore implements DocumentStore {
        private String profileId = "profile-1";
        private String documentId;
        private String status;
        private String errors;
        private java.util.List<org.deyaar.einvoicing.oracle.PendingDocument> pending = java.util.List.of();

        @Override
        public SaveResult save(DocumentFamily family, String legalEntityErpId, JsonNode body) {
            return new SaveResult("doc-1", profileId);
        }

        @Override
        public JsonNode supplierParty(String legalEntityErpId, JsonNode body) {
            return new ObjectMapper().valueToTree(java.util.Map.of(
                    "party_name", "Supplier LLC",
                    "endpoint_id", "1000305605"
            ));
        }

        @Override
        public JsonNode legalEntityParty(String legalEntityErpId, JsonNode body) {
            return new ObjectMapper().valueToTree(java.util.Map.of(
                    "party_name", "Seller LLC",
                    "party_tax_scheme", java.util.Map.of("company_id", "100000000000003", "tax_scheme", "VAT")
            ));
        }

        @Override
        public JsonNode customerParty(String legalEntityErpId, JsonNode body) {
            return new ObjectMapper().valueToTree(java.util.Map.of(
                    "name", "Buyer",
                    "party_name", "Buyer LLC",
                    "tin", "123456789012345",
                    "postal_address", java.util.Map.of(
                            "street_name", "Al Taawun Street",
                            "city_name", "Sharjah",
                            "country_subentity", "SHJ",
                            "country_code", "AE",
                            "country", "United Arab Emirates"
                    )
            ));
        }

        @Override
        public JsonNode dashboard(String legalEntityErpId) {
            return new ObjectMapper().createObjectNode().put("legal_entity_erp_id", legalEntityErpId);
        }

        @Override
        public java.util.List<JsonNode> listPurchaseInvoices(String legalEntityErpId) {
            return java.util.List.of(new ObjectMapper().createObjectNode().put("document_number", "PINV-1"));
        }

        @Override
        public java.util.Optional<JsonNode> salesInvoiceDetails(String legalEntityErpId, String documentNumber) {
            return java.util.Optional.empty();
        }

        @Override
        public java.util.List<JsonNode> listSalesInvoices(String legalEntityErpId) {
            return java.util.List.of();
        }

        @Override
        public java.util.Optional<org.deyaar.einvoicing.oracle.PendingDocument> salesInvoiceDocument(String legalEntityErpId, String documentNumber) {
            return java.util.Optional.empty();
        }

        @Override
        public java.util.Optional<String> purchaseInvoiceId(String legalEntityErpId, String documentNumber) {
            return java.util.Optional.empty();
        }

        @Override
        public void assignPurchaseInvoiceLegalEntity(String documentNumber, String legalEntityErpId) {
        }

        @Override
        public void savePurchaseInvoiceReferences(String legalEntityErpId, String documentNumber, JsonNode body) {
        }

        @Override
        public java.util.Optional<JsonNode> find(DocumentFamily family, String legalEntityErpId, String documentNumber) {
            return Optional.empty();
        }

        @Override
        public java.util.List<org.deyaar.einvoicing.oracle.PendingDocument> pending() {
            return pending;
        }

        @Override
        public void updateSubmission(DocumentFamily family, String documentId, String status, String errors, String marminDocumentId) {
            this.documentId = documentId;
            this.status = status;
            this.errors = errors;
        }
    }
}
