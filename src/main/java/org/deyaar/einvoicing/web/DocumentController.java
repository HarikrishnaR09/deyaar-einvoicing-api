package org.deyaar.einvoicing.web;

import tools.jackson.databind.JsonNode;
import org.deyaar.einvoicing.document.DocumentFamily;
import org.deyaar.einvoicing.document.DocumentService;
import org.deyaar.einvoicing.document.PurchaseListFilter;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api")
public class DocumentController {
    private final DocumentService documents;

    public DocumentController(DocumentService documents) {
        this.documents = documents;
    }

    @PostMapping("/purchase-invoices/{legalEntityErpId}")
    public ResponseEntity<?> createPurchaseInvoice(@PathVariable String legalEntityErpId, @RequestBody JsonNode body) {
        return documents.create(DocumentFamily.PURCHASE_INVOICE, legalEntityErpId, body);
    }

    @GetMapping("/dashboard/{legalEntityErpId}")
    public JsonNode dashboard(@PathVariable String legalEntityErpId) {
        return documents.dashboard(legalEntityErpId);
    }

    @GetMapping("/sales-invoices/{legalEntityErpId}")
    public JsonNode getSalesInvoice(@PathVariable String legalEntityErpId) {
        return documents.listSalesInvoices(legalEntityErpId);
    }

    @GetMapping("/sales-invoices/{legalEntityErpId}/{documentNumber}/details")
    public JsonNode salesInvoiceDetails(@PathVariable String legalEntityErpId, @PathVariable String documentNumber) {
        return documents.salesInvoiceDetails(legalEntityErpId, documentNumber)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Invoice not found"));
    }

    @GetMapping("/purchase-orders")
    public JsonNode listPurchaseOrders(@RequestParam("endpoint_id") String endpointId) {
        return documents.listPurchaseOrders(endpointId);
    }

    @PostMapping("/purchase-invoices/{legalEntityErpId}/{documentNumber}/purchase-order")
    public JsonNode assignPurchaseOrder(
            @PathVariable String legalEntityErpId,
            @PathVariable String documentNumber,
            @RequestBody JsonNode body
    ) {
        return documents.assignPurchaseOrder(legalEntityErpId, documentNumber, body);
    }

    @PostMapping("/purchase-invoices/{documentNumber}/legal-entity")
    public JsonNode assignPurchaseInvoiceLegalEntity(
            @PathVariable String documentNumber,
            @RequestBody JsonNode body
    ) {
        return documents.assignPurchaseInvoiceLegalEntity(documentNumber, body);
    }

    @PostMapping("/purchase-invoices/{legalEntityErpId}/{documentNumber}/references")
    public JsonNode savePurchaseInvoiceReferences(
            @PathVariable String legalEntityErpId,
            @PathVariable String documentNumber,
            @RequestBody JsonNode body
    ) {
        return documents.savePurchaseInvoiceReferences(legalEntityErpId, documentNumber, body);
    }

    @PostMapping("/purchase-credit-notes/{legalEntityErpId}/{documentNumber}/references")
    public JsonNode savePurchaseCreditNoteReferences(
            @PathVariable String legalEntityErpId,
            @PathVariable String documentNumber,
            @RequestBody JsonNode body
    ) {
        return documents.savePurchaseReferences(DocumentFamily.PURCHASE_CREDIT_NOTE, legalEntityErpId, documentNumber, body);
    }

    @PostMapping("/purchase-invoices/{legalEntityErpId}/{documentNumber}/validate")
    public JsonNode validatePurchaseInvoice(@PathVariable String legalEntityErpId, @PathVariable String documentNumber) {
        return documents.validatePurchaseInvoice(legalEntityErpId, documentNumber);
    }

    @PostMapping("/purchase-credit-notes/{legalEntityErpId}/{documentNumber}/purchase-order")
    public JsonNode assignPurchaseCreditNoteOrder(
            @PathVariable String legalEntityErpId,
            @PathVariable String documentNumber,
            @RequestBody JsonNode body
    ) {
        return documents.assignPurchaseOrder(DocumentFamily.PURCHASE_CREDIT_NOTE, legalEntityErpId, documentNumber, body);
    }

    @PostMapping("/purchase-credit-notes/{legalEntityErpId}/{documentNumber}/validate")
    public JsonNode validatePurchaseCreditNote(@PathVariable String legalEntityErpId, @PathVariable String documentNumber) {
        return documents.validatePurchaseCreditNote(legalEntityErpId, documentNumber);
    }

    @GetMapping("/purchase-credit-notes/{customerEndpointId}")
    public JsonNode listPurchaseCreditNotes(
            @PathVariable String customerEndpointId,
            @RequestParam(name = "submission_status", required = false) List<String> submissionStatuses,
            @RequestParam(name = "supplier", required = false) List<String> suppliers,
            @RequestParam(name = "q", required = false) String query
    ) {
        return documents.listPurchaseCreditNotes(
                customerEndpointId,
                PurchaseListFilter.of(submissionStatuses, suppliers, query)
        );
    }

    @GetMapping("/purchase-invoices/{customerEndpointId}")
    public JsonNode getPurchaseInvoice(
            @PathVariable String customerEndpointId,
            @RequestParam(name = "document_number", required = false) String documentNumber,
            @RequestParam(name = "submission_status", required = false) List<String> submissionStatuses,
            @RequestParam(name = "supplier", required = false) List<String> suppliers,
            @RequestParam(name = "q", required = false) String query
    ) {
        if (documentNumber == null || documentNumber.isBlank()) {
            return documents.listPurchaseInvoices(
                    customerEndpointId,
                    PurchaseListFilter.of(submissionStatuses, suppliers, query)
            );
        }
        return find(DocumentFamily.PURCHASE_INVOICE, customerEndpointId, documentNumber, "Purchase invoice not found");
    }

    private JsonNode find(DocumentFamily family, String legalEntityErpId, String documentNumber, String missing) {
        return documents.find(family, legalEntityErpId, documentNumber)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, missing));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> missing(ResponseStatusException exception) {
        return ResponseEntity.status(exception.getStatusCode())
                .body(new ErrorResponse().addError("message", exception.getReason()));
    }
}
