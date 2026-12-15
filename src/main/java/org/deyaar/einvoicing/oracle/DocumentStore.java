package org.deyaar.einvoicing.oracle;

import tools.jackson.databind.JsonNode;
import org.deyaar.einvoicing.document.DocumentFamily;
import org.deyaar.einvoicing.document.PurchaseListFilter;

import java.util.List;
import java.util.Optional;

import static java.util.Collections.emptyList;

public interface DocumentStore {
    SaveResult save(DocumentFamily family, String legalEntityErpId, JsonNode body);

    JsonNode customerParty(String legalEntityErpId, JsonNode body);

    JsonNode supplierParty(String legalEntityErpId, JsonNode body);

    JsonNode legalEntityParty(String legalEntityErpId, JsonNode body);

    Optional<JsonNode> find(DocumentFamily family, String legalEntityErpId, String documentNumber);

    List<JsonNode> listPurchaseInvoices(String customerEndpointId);

    default List<JsonNode> listPurchaseInvoices(String customerEndpointId, PurchaseListFilter filter) {
        return listPurchaseInvoices(customerEndpointId);
    }

    default List<JsonNode> listPurchaseCreditNotes(String customerEndpointId) {
        return listPurchaseCreditNotes(customerEndpointId, PurchaseListFilter.defaults());
    }

    default List<JsonNode> listPurchaseCreditNotes(String customerEndpointId, PurchaseListFilter filter) {
        return List.of();
    }

    default List<String> listPurchaseSuppliers(DocumentFamily family, String customerEndpointId) {
        return List.of();
    }

    List<JsonNode> listSalesInvoices(String legalEntityErpId);

    Optional<JsonNode> salesInvoiceDetails(String legalEntityErpId, String documentNumber);

    Optional<PendingDocument> salesInvoiceDocument(String legalEntityErpId, String documentNumber);

    default Optional<String> purchaseDocumentId(DocumentFamily family, String legalEntityErpId, String documentNumber) {
        return purchaseInvoiceId(legalEntityErpId, documentNumber);
    }

    default void updatePurchaseSubmission(DocumentFamily family, String documentId, String status, String error) {
        updatePurchaseSubmission(documentId, status, error);
    }

    default boolean matchesPurchaseOrder(DocumentFamily family, String documentId) {
        return matchesPurchaseOrder(documentId);
    }

    default void assignPurchaseOrder(DocumentFamily family, String legalEntityErpId, String documentNumber, String poNumber) {
        assignPurchaseOrder(legalEntityErpId, documentNumber, poNumber);
    }

    Optional<String> purchaseInvoiceId(String legalEntityErpId, String documentNumber);

    void assignPurchaseInvoiceLegalEntity(String documentNumber, String legalEntityErpId);

    default void updatePurchaseSubmission(String documentId, String status, String error) {
    }

    void savePurchaseInvoiceReferences(String legalEntityErpId, String documentNumber, JsonNode body);

    default void savePurchaseReferences(DocumentFamily family, String legalEntityErpId, String documentNumber, JsonNode body) {
        savePurchaseInvoiceReferences(legalEntityErpId, documentNumber, body);
    }

    default boolean matchesPurchaseOrder(String documentId) {
        return false;
    }

    default List<JsonNode> listPurchaseOrders(String endpointId) {
        return emptyList();
    }

    default void assignPurchaseOrder(String legalEntityErpId, String documentNumber, String poNumber) {
    }

    JsonNode dashboard(String legalEntityErpId);

    List<PendingDocument> pending();

    void updateSubmission(DocumentFamily family, String documentId, String status, String errors, String marminDocumentId);
}
