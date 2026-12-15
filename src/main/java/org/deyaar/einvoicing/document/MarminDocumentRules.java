package org.deyaar.einvoicing.document;

import com.fasterxml.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.deyaar.einvoicing.web.ErrorResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.deyaar.einvoicing.web.ValidationException;
import org.marmin.core.common.TransactionTypeEndpointEnricher;
import org.marmin.core.contracts.PurchaseCreditNoteRequest;
import org.marmin.core.contracts.PurchaseInvoiceRequest;
import org.marmin.core.contracts.SalesCreditNoteRequest;
import org.marmin.core.contracts.SalesInvoiceRequest;
import org.marmin.core.validation.DocumentStructureValidation;
import org.marmin.core.validation.pint.context.PurchaseCreditNoteValidationContext;
import org.marmin.core.validation.pint.context.PurchaseInvoiceValidationContext;
import org.marmin.core.validation.pint.context.SaleCreditNoteValidationContext;
import org.marmin.core.validation.pint.context.SaleInvoiceValidationContext;
import org.marmin.core.validation.pint.engine.purchase_credit_note.PurchaseCreditNotePhase2ValidationEngine;
import org.marmin.core.validation.pint.engine.purchase_credit_note.PurchaseCreditNotePreliminaryValidationEngine;
import org.marmin.core.validation.pint.engine.purchase_invoice.PurchaseInvoicePhase2ValidationEngine;
import org.marmin.core.validation.pint.engine.purchase_invoice.PurchaseInvoicePreliminaryValidationEngine;
import org.marmin.core.validation.pint.engine.sale_credit_note.SaleCreditNotePhase2ValidationEngine;
import org.marmin.core.validation.pint.engine.sale_credit_note.SaleCreditNotePreliminaryValidationEngine;
import org.marmin.core.validation.pint.engine.sale_invoice.SaleInvoicePhase2ValidationEngine;
import org.marmin.core.validation.pint.engine.sale_invoice.SaleInvoicePreliminaryValidationEngine;
import org.springframework.stereotype.Component;

@Component
public class MarminDocumentRules implements DocumentRules {
    private final ObjectMapper mapper;
    private final com.fasterxml.jackson.databind.ObjectMapper marminMapper;
    private final SaleInvoicePreliminaryValidationEngine salesInvoicePreliminary;
    private final SaleInvoicePhase2ValidationEngine salesInvoicePhase2;
    private final SaleCreditNotePreliminaryValidationEngine salesCreditNotePreliminary;
    private final SaleCreditNotePhase2ValidationEngine salesCreditNotePhase2;
    private final PurchaseInvoicePreliminaryValidationEngine purchaseInvoicePreliminary;
    private final PurchaseInvoicePhase2ValidationEngine purchaseInvoicePhase2;
    private final PurchaseCreditNotePreliminaryValidationEngine purchaseCreditNotePreliminary;
    private final PurchaseCreditNotePhase2ValidationEngine purchaseCreditNotePhase2;

    public MarminDocumentRules(
            ObjectMapper mapper,
            @Qualifier("jackson2ObjectMapper") com.fasterxml.jackson.databind.ObjectMapper marminMapper,
            SaleInvoicePreliminaryValidationEngine salesInvoicePreliminary,
            SaleInvoicePhase2ValidationEngine salesInvoicePhase2,
            SaleCreditNotePreliminaryValidationEngine salesCreditNotePreliminary,
            SaleCreditNotePhase2ValidationEngine salesCreditNotePhase2,
            PurchaseInvoicePreliminaryValidationEngine purchaseInvoicePreliminary,
            PurchaseInvoicePhase2ValidationEngine purchaseInvoicePhase2,
            PurchaseCreditNotePreliminaryValidationEngine purchaseCreditNotePreliminary,
            PurchaseCreditNotePhase2ValidationEngine purchaseCreditNotePhase2
    ) {
        this.mapper = mapper;
        this.marminMapper = marminReader(marminMapper);
        this.salesInvoicePreliminary = salesInvoicePreliminary;
        this.salesInvoicePhase2 = salesInvoicePhase2;
        this.salesCreditNotePreliminary = salesCreditNotePreliminary;
        this.salesCreditNotePhase2 = salesCreditNotePhase2;
        this.purchaseInvoicePreliminary = purchaseInvoicePreliminary;
        this.purchaseInvoicePhase2 = purchaseInvoicePhase2;
        this.purchaseCreditNotePreliminary = purchaseCreditNotePreliminary;
        this.purchaseCreditNotePhase2 = purchaseCreditNotePhase2;
    }

    @Override
    public void validate(DocumentFamily family, String legalEntityErpId, JsonNode body) {
        try {
            switch (family) {
                case SALES_INVOICE -> validateSalesInvoice(legalEntityErpId, body);
                case SALES_CREDIT_NOTE -> validateSalesCreditNote(legalEntityErpId, body);
                case PURCHASE_INVOICE -> validatePurchaseInvoice(legalEntityErpId, body);
                case PURCHASE_CREDIT_NOTE -> validatePurchaseCreditNote(legalEntityErpId, body);
            }
        } catch (org.marmin.common.exceptions.ValidationException exception) {
            ErrorResponse errors = new ErrorResponse();
            exception.getErrorResponse().getErrors().forEach(errors::addError);
            throw new ValidationException(errors);
        }
    }

    private void validateSalesInvoice(String legalEntityErpId, JsonNode body) {
        SalesInvoiceRequest request = marminRequest(body, SalesInvoiceRequest.class);
        TransactionTypeEndpointEnricher.enrich(request);
        DocumentStructureValidation.validateInvoiceRequest(request);
        SaleInvoiceValidationContext context = SaleInvoiceValidationContext.forCreate(legalEntityErpId, request, true);
        salesInvoicePreliminary.validate(context);
        salesInvoicePhase2.validate(context);
    }

    private void validateSalesCreditNote(String legalEntityErpId, JsonNode body) {
        SalesCreditNoteRequest request = marminRequest(body, SalesCreditNoteRequest.class);
        TransactionTypeEndpointEnricher.enrich(request);
        DocumentStructureValidation.validateCreditNoteRequest(request);
        SaleCreditNoteValidationContext context = SaleCreditNoteValidationContext.forCreate(legalEntityErpId, request, true);
        salesCreditNotePreliminary.validate(context);
        salesCreditNotePhase2.validate(context);
    }

    private void validatePurchaseInvoice(String legalEntityErpId, JsonNode body) {
        PurchaseInvoiceRequest request = marminRequest(body, PurchaseInvoiceRequest.class);
        TransactionTypeEndpointEnricher.enrich(request);
        DocumentStructureValidation.validateInvoiceRequest(request);
        PurchaseInvoiceValidationContext context = PurchaseInvoiceValidationContext.forCreate(legalEntityErpId, request, true);
        purchaseInvoicePreliminary.validate(context);
        purchaseInvoicePhase2.validate(context);
    }

    private <T> T marminRequest(JsonNode body, Class<T> type) {
        try {
            return marminMapper.readValue(mapper.writeValueAsString(body), type);
        } catch (Exception exception) {
            ErrorResponse errors = new ErrorResponse();
            errors.addError("message", exception.getMessage());
            throw new ValidationException(errors);
        }
    }

    static com.fasterxml.jackson.databind.ObjectMapper marminReader(com.fasterxml.jackson.databind.ObjectMapper source) {
        return source.copy().enable(DeserializationFeature.ACCEPT_SINGLE_VALUE_AS_ARRAY);
    }

    private void validatePurchaseCreditNote(String legalEntityErpId, JsonNode body) {
        PurchaseCreditNoteRequest request = marminRequest(body, PurchaseCreditNoteRequest.class);
        TransactionTypeEndpointEnricher.enrich(request);
        DocumentStructureValidation.validateCreditNoteRequest(request);
        PurchaseCreditNoteValidationContext context = PurchaseCreditNoteValidationContext.forCreate(legalEntityErpId, request, true);
        purchaseCreditNotePreliminary.validate(context);
        purchaseCreditNotePhase2.validate(context);
    }
}
