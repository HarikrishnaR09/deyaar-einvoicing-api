package org.deyaar.einvoicing.document;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import org.deyaar.einvoicing.marmin.MarminClient;
import org.deyaar.einvoicing.oracle.DocumentRejectedException;
import org.deyaar.einvoicing.portal.PortalAccess;
import org.deyaar.einvoicing.oracle.DocumentStore;
import org.deyaar.einvoicing.oracle.PendingDocument;
import org.deyaar.einvoicing.oracle.SaveResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

@Service
public class DocumentService {
    private final DocumentStore store;
    private final MarminClient marmin;
    private final ObjectMapper mapper;
    private final PortalAccess portalAccess;

    public DocumentService(DocumentStore store, MarminClient marmin, ObjectMapper mapper) {
        this(store, marmin, mapper, null);
    }

    @Autowired
    public DocumentService(
            DocumentStore store,
            MarminClient marmin,
            ObjectMapper mapper,
            PortalAccess portalAccess
    ) {
        this.store = store;
        this.marmin = marmin;
        this.mapper = mapper;
        this.portalAccess = portalAccess;
    }

    public ResponseEntity<?> create(DocumentFamily family, String legalEntityErpId, JsonNode body) {
        requireErp(legalEntityErpId);
        ObjectNode outbound = (ObjectNode) body.deepCopy();
        if (family == DocumentFamily.PURCHASE_INVOICE) {
            outbound.set("accounting_customer_party", store.legalEntityParty(legalEntityErpId, body));
            outbound.set("accounting_supplier_party", store.supplierParty(legalEntityErpId, body));
        } else if (family == DocumentFamily.PURCHASE_CREDIT_NOTE) {
            outbound.set("accounting_customer_party", store.customerParty(legalEntityErpId, body));
            outbound.set("accounting_supplier_party", store.supplierParty(legalEntityErpId, body));
        } else {
            outbound.set("accounting_customer_party", store.customerParty(legalEntityErpId, body));
            outbound.set("accounting_supplier_party", store.legalEntityParty(legalEntityErpId, body));
        }
        SaveResult saved = store.save(family, legalEntityErpId, body);
        MarminClient.MarminResult result = saved.replacedUuid() == null
                ? marmin.create(family, saved.marminProfileId(), outbound)
                : marmin.resubmit(family, saved.marminProfileId(), saved.replacedUuid(), outbound);
        record(family, saved.documentId(), result);
        keepUuidForRetry(family, saved.documentId(), saved.replacedUuid(), result);
        if (!result.skipped() && !result.accepted()) {
            return ResponseEntity.status(result.status())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(result.body().getBytes(StandardCharsets.UTF_8));
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(response(saved.documentId(), legalEntityErpId, body, result));
    }

    public ResponseEntity<JsonNode> submitPending() {
        ArrayNode postings = mapper.createArrayNode();
        int errorStatus = 0;
        for (PendingDocument document : store.pending()) {
            MarminClient.MarminResult result = marmin.create(
                    document.family(),
                    document.marminProfileId(),
                    document.body()
            );
            record(document.family(), document.documentId(), result);
            ObjectNode row = mapper.createObjectNode();
            row.put("document_family", document.family().table());
            row.put("document_number", document.documentNumber());
            row.put("legal_entity_erp_id", document.legalEntityErpId());
            row.put("document_id", document.documentId());
            row.put("submission_status", result.skipped() ? "Pending" : result.accepted() ? "Success" : "Failed");
            if (!result.accepted()) {
                row.put("error", result.skipped() ? "profile_id is not set" : result.body());
            }
            if (!result.skipped() && !result.accepted() && errorStatus == 0) {
                errorStatus = result.status() > 0 ? result.status() : HttpStatus.BAD_GATEWAY.value();
            }
            postings.add(row);
        }
        ObjectNode response = mapper.createObjectNode();
        response.set("postings", postings);
        if (errorStatus != 0) {
            return ResponseEntity.status(errorStatus).body(response);
        }
        return ResponseEntity.ok(response);
    }

    private void keepUuidForRetry(DocumentFamily family, String documentId, String replacedUuid, MarminClient.MarminResult result) {
        if (replacedUuid == null || result.skipped() || result.accepted()) {
            return;
        }
        store.updateSubmission(family, documentId, "Failed", result.body(), replacedUuid);
    }

    private void record(DocumentFamily family, String documentId, MarminClient.MarminResult result) {
        if (result.skipped()) {
            return;
        }
        store.updateSubmission(
                family,
                documentId,
                result.accepted() ? "Success" : "Failed",
                result.accepted() ? null : result.body(),
                result.documentId()
        );
    }

    private ObjectNode response(String documentId, String legalEntityErpId, JsonNode body, MarminClient.MarminResult result) {
        ObjectNode response = (ObjectNode) body.deepCopy();
        response.put("id", documentId);
        response.put("legal_entity_erp_id", legalEntityErpId);
        response.put("submission_status", result.skipped() ? "Pending" : "Success");
        if (result.skipped()) {
            response.put("error", "profile_id is not set");
        }
        if (result.documentId() != null) {
            response.put("uuid", result.documentId());
        }
        return response;
    }

    public JsonNode dashboard(String legalEntityErpId) {
        requireErp(legalEntityErpId);
        return store.dashboard(legalEntityErpId);
    }

    public JsonNode assignPurchaseInvoiceLegalEntity(String documentNumber, JsonNode body) {
        String legalEntityErpId = body.path("legal_entity_erp_id").asText("");
        requireErp(legalEntityErpId);
        if (legalEntityErpId.isBlank()) {
            throw new DocumentRejectedException("missing legal_entity_erp_id");
        }
        store.assignPurchaseInvoiceLegalEntity(documentNumber, legalEntityErpId);
        ObjectNode response = mapper.createObjectNode();
        response.put("document_number", documentNumber);
        response.put("legal_entity_erp_id", legalEntityErpId);
        return response;
    }

    public JsonNode savePurchaseInvoiceReferences(String legalEntityErpId, String documentNumber, JsonNode body) {
        return savePurchaseReferences(DocumentFamily.PURCHASE_INVOICE, legalEntityErpId, documentNumber, body);
    }

    public JsonNode savePurchaseReferences(DocumentFamily family, String legalEntityErpId, String documentNumber, JsonNode body) {
        requireErp(legalEntityErpId);
        store.savePurchaseReferences(family, legalEntityErpId, documentNumber, body);
        ObjectNode response = mapper.createObjectNode();
        response.put("document_number", documentNumber);
        response.put("legal_entity_erp_id", legalEntityErpId);
        return response;
    }

    public JsonNode listSalesInvoices(String legalEntityErpId) {
        requireErp(legalEntityErpId);
        ArrayNode invoices = mapper.createArrayNode();
        store.listSalesInvoices(legalEntityErpId).forEach(invoices::add);
        ObjectNode response = mapper.createObjectNode();
        response.set("sales_invoices", invoices);
        return response;
    }

    public Optional<JsonNode> salesInvoiceDetails(String legalEntityErpId, String documentNumber) {
        requireErp(legalEntityErpId);
        return store.salesInvoiceDetails(legalEntityErpId, documentNumber);
    }

    public JsonNode sendSalesInvoiceToAsp(String legalEntityErpId, String documentNumber) {
        requireErp(legalEntityErpId);
        PendingDocument document = store.salesInvoiceDocument(legalEntityErpId, documentNumber)
                .orElseThrow(() -> new DocumentRejectedException("master_not_found document_number " + documentNumber));
        JsonNode row = store.listSalesInvoices(legalEntityErpId).stream()
                .filter(invoice -> documentNumber.equals(invoice.path("document_number").asText()))
                .findFirst()
                .orElse(mapper.createObjectNode());
        String current = row.path("submission_status").asText("");
        if ("Success".equals(current) || "Pending".equals(current)) {
            throw new DocumentRejectedException("a sales invoice with status " + current + " cannot be sent to the ASP again");
        }
        String previousUuid = row.hasNonNull("uuid") ? row.get("uuid").asText() : null;
        ObjectNode outbound = (ObjectNode) document.body().deepCopy();
        outbound.set("accounting_supplier_party", store.legalEntityParty(legalEntityErpId, outbound));
        MarminClient.MarminResult result = previousUuid == null
                ? marmin.create(DocumentFamily.SALES_INVOICE, document.marminProfileId(), outbound)
                : marmin.resubmit(DocumentFamily.SALES_INVOICE, document.marminProfileId(), previousUuid, outbound);
        record(DocumentFamily.SALES_INVOICE, document.documentId(), result);
        keepUuidForRetry(DocumentFamily.SALES_INVOICE, document.documentId(), previousUuid, result);
        ObjectNode response = mapper.createObjectNode();
        response.put("document_number", documentNumber);
        response.put("legal_entity_erp_id", legalEntityErpId);
        response.put("submission_status", result.skipped() ? "Pending" : result.accepted() ? "Success" : "Failed");
        if (result.documentId() != null) {
            response.put("uuid", result.documentId());
        }
        if (result.skipped()) {
            response.put("error", "profile_id is not set");
        } else if (!result.accepted()) {
            response.put("error", result.body());
        }
        return response;
    }

    public JsonNode listPurchaseOrders(String endpointId) {
        requireEndpoint(endpointId);
        if (endpointId == null || endpointId.isBlank()) {
            throw new DocumentRejectedException("missing endpoint_id");
        }
        ArrayNode orders = mapper.createArrayNode();
        store.listPurchaseOrders(endpointId).forEach(orders::add);
        ObjectNode response = mapper.createObjectNode();
        response.set("purchase_orders", orders);
        return response;
    }

    public JsonNode assignPurchaseOrder(String legalEntityErpId, String documentNumber, JsonNode body) {
        return assignPurchaseOrder(DocumentFamily.PURCHASE_INVOICE, legalEntityErpId, documentNumber, body);
    }

    public JsonNode assignPurchaseOrder(DocumentFamily family, String legalEntityErpId, String documentNumber, JsonNode body) {
        requireErp(legalEntityErpId);
        String poNumber = body.path("po_number").asText("").trim();
        if (poNumber.isBlank()) {
            throw new DocumentRejectedException("missing po_number");
        }
        store.assignPurchaseOrder(family, legalEntityErpId, documentNumber, poNumber);
        ObjectNode response = mapper.createObjectNode();
        response.put("document_number", documentNumber);
        response.put("legal_entity_erp_id", legalEntityErpId);
        response.put("po_number", poNumber);
        response.put("po_matched", true);
        return response;
    }

    public JsonNode validatePurchaseInvoice(String legalEntityErpId, String documentNumber) {
        return validatePurchase(DocumentFamily.PURCHASE_INVOICE, legalEntityErpId, documentNumber);
    }

    public JsonNode validatePurchaseCreditNote(String legalEntityErpId, String documentNumber) {
        return validatePurchase(DocumentFamily.PURCHASE_CREDIT_NOTE, legalEntityErpId, documentNumber);
    }

    private JsonNode validatePurchase(DocumentFamily family, String legalEntityErpId, String documentNumber) {
        requireErp(legalEntityErpId);
        String documentId = store.purchaseDocumentId(family, legalEntityErpId, documentNumber)
                .orElseThrow(() -> new DocumentRejectedException("master_not_found document_number " + documentNumber));
        if (!store.matchesPurchaseOrder(family, documentId)) {
            throw new DocumentRejectedException("purchase order does not match this invoice");
        }
        store.updatePurchaseSubmission(family, documentId, "VALIDATED", null);
        ObjectNode response = mapper.createObjectNode();
        response.put("document_number", documentNumber);
        response.put("legal_entity_erp_id", legalEntityErpId);
        response.put("submission_status", "VALIDATED");
        return response;
    }

    public JsonNode listPurchaseInvoices(String customerEndpointId) {
        return listPurchaseInvoices(customerEndpointId, PurchaseListFilter.defaults());
    }

    public JsonNode listPurchaseInvoices(String customerEndpointId, PurchaseListFilter filter) {
        requireEndpoint(customerEndpointId);
        PurchaseListFilter effective = filter == null ? PurchaseListFilter.defaults() : filter;
        ArrayNode invoices = mapper.createArrayNode();
        store.listPurchaseInvoices(customerEndpointId, effective).forEach(invoices::add);
        ObjectNode response = mapper.createObjectNode();
        response.set("purchase_invoices", invoices);
        putPurchaseFilterOptions(response, DocumentFamily.PURCHASE_INVOICE, customerEndpointId);
        return response;
    }

    public JsonNode listPurchaseCreditNotes(String customerEndpointId) {
        return listPurchaseCreditNotes(customerEndpointId, PurchaseListFilter.defaults());
    }

    public JsonNode listPurchaseCreditNotes(String customerEndpointId, PurchaseListFilter filter) {
        requireEndpoint(customerEndpointId);
        PurchaseListFilter effective = filter == null ? PurchaseListFilter.defaults() : filter;
        ArrayNode notes = mapper.createArrayNode();
        store.listPurchaseCreditNotes(customerEndpointId, effective).forEach(notes::add);
        ObjectNode response = mapper.createObjectNode();
        response.set("purchase_credit_notes", notes);
        putPurchaseFilterOptions(response, DocumentFamily.PURCHASE_CREDIT_NOTE, customerEndpointId);
        return response;
    }

    private void putPurchaseFilterOptions(ObjectNode response, DocumentFamily family, String customerEndpointId) {
        ArrayNode statuses = mapper.createArrayNode();
        PurchaseListFilter.DEFAULT_STATUSES.forEach(statuses::add);
        for (String status : List.of("Failed", "VALIDATED", "Success sent to ERP", "Failed send to ERP")) {
            statuses.add(status);
        }
        response.set("submission_statuses", statuses);
        ArrayNode suppliers = mapper.createArrayNode();
        store.listPurchaseSuppliers(family, customerEndpointId).forEach(suppliers::add);
        response.set("suppliers", suppliers);
    }

    public Optional<JsonNode> find(DocumentFamily family, String legalEntityErpId, String documentNumber) {
        requireErp(legalEntityErpId);
        return store.find(family, legalEntityErpId, documentNumber);
    }

    private void requireErp(String legalEntityErpId) {
        if (portalAccess != null) {
            portalAccess.requireErp(legalEntityErpId);
        }
    }

    private void requireEndpoint(String endpointId) {
        if (portalAccess != null) {
            portalAccess.requireEndpoint(endpointId);
        }
    }
}
