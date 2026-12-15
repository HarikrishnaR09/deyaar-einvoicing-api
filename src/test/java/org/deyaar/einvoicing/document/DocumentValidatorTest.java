package org.deyaar.einvoicing.document;

import tools.jackson.databind.ObjectMapper;
import org.deyaar.einvoicing.web.ValidationException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocumentValidatorTest {
    private final DocumentValidator validator = new DocumentValidator();
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void salesInvoiceRequiresCustomerErpId() throws Exception {
        ValidationException exception = assertThrows(ValidationException.class, () -> validator.validate(
                DocumentFamily.SALES_INVOICE,
                mapper.readTree("""
                        {
                          "document_number": "INV-1",
                          "profile_execution_id": "00000000",
                          "issue_date": "2026-07-09",
                          "document_currency_code": "AED",
                          "invoice_type_code": "380",
                          "document_lines": [{
                            "quantity": 1,
                            "unit_code": "EA",
                            "name": "Service",
                            "description": "Consulting",
                            "price": {"base_amount": 100},
                            "classified_tax_category": {"id": "S", "percent": 5}
                          }]
                        }
                        """)
        ));
        assertEquals("Customer ERP id is mandatory", exception.getErrorResponse().getErrors().get("customer_erp_id"));
    }

    @Test
    void purchaseInvoiceRequiresSupplierEndpoint() throws Exception {
        ValidationException exception = assertThrows(ValidationException.class, () -> validator.validate(
                DocumentFamily.PURCHASE_INVOICE,
                mapper.readTree("""
                        {
                          "document_number": "PINV-1",
                          "profile_execution_id": "00000000",
                          "issue_date": "2026-07-09",
                          "document_currency_code": "AED",
                          "invoice_type_code": "389",
                          "customer_erp_id": "cust-1",
                          "document_lines": [{
                            "quantity": 1,
                            "unit_code": "EA",
                            "name": "Service",
                            "description": "Consulting",
                            "price": {"base_amount": 100},
                            "classified_tax_category": {"id": "S", "percent": 5}
                          }]
                        }
                        """)
        ));
        assertTrue(exception.getErrorResponse().getErrors().containsKey("accounting_supplier_party.endpoint_id"));
    }

    @Test
    void creditNoteVolumeDiscountRejectsBillingReference() throws Exception {
        ValidationException exception = assertThrows(ValidationException.class, () -> validator.validate(
                DocumentFamily.SALES_CREDIT_NOTE,
                mapper.readTree("""
                        {
                          "document_number": "CN-1",
                          "profile_execution_id": "00000000",
                          "issue_date": "2026-07-09",
                          "document_currency_code": "AED",
                          "credit_note_type_code": "381",
                          "discrepancy_response": "VD",
                          "customer_erp_id": "cust-1",
                          "billing_reference": [{"id": "INV-1"}],
                          "document_lines": [{
                            "quantity": 1,
                            "unit_code": "EA",
                            "name": "Service",
                            "description": "Consulting",
                            "price": {"base_amount": 100},
                            "classified_tax_category": {"id": "S", "percent": 5}
                          }]
                        }
                        """)
        ));
        assertEquals(
                "Billing reference must not be provided when discrepancy response is VD",
                exception.getErrorResponse().getErrors().get("billing_reference")
        );
    }

    @Test
    void othersBillingFrequencyRequiresANote() throws Exception {
        ValidationException exception = assertThrows(ValidationException.class, () -> validator.validate(
                DocumentFamily.SALES_INVOICE,
                mapper.readTree("""
                        {
                          "document_number": "EX-TXN-SUMMARY",
                          "profile_execution_id": "00010000",
                          "issue_date": "2026-10-16",
                          "document_currency_code": "AED",
                          "invoice_type_code": "380",
                          "customer_erp_id": "cust-1",
                          "invoice_period": {"start_date": "2026-10-01", "end_date": "2026-10-16", "description": "OTH"},
                          "document_lines": [{
                            "quantity": 1,
                            "unit_code": "EA",
                            "name": "Consulting service",
                            "description": "Consulting service",
                            "price": {"base_amount": 1000},
                            "classified_tax_category": {"id": "S", "percent": 5}
                          }]
                        }
                        """)
        ));
        assertEquals("A note is required when the billing frequency is Others", exception.getErrorResponse().getErrors().get("note"));
    }

    @Test
    void exportRequiresNonAeDelivery() throws Exception {
        ValidationException exception = assertThrows(ValidationException.class, () -> validator.validate(
                DocumentFamily.SALES_INVOICE,
                mapper.readTree("""
                        {
                          "document_number": "INV-1",
                          "profile_execution_id": "00000001",
                          "issue_date": "2026-07-09",
                          "document_currency_code": "AED",
                          "invoice_type_code": "380",
                          "customer_erp_id": "cust-1",
                          "delivery": {"delivery_location": {"address": {"country_code": "AE"}}},
                          "document_lines": [{
                            "quantity": 1,
                            "unit_code": "EA",
                            "name": "Service",
                            "description": "Consulting",
                            "price": {"base_amount": 100},
                            "classified_tax_category": {"id": "S", "percent": 5}
                          }]
                        }
                        """)
        ));
        assertTrue(exception.getErrorResponse().getErrors().containsKey("delivery.delivery_location.address.country_code"));
    }

    @Test
    void requestWithOnlyCustomerErpIdIsAccepted() throws Exception {
        validator.validate(DocumentFamily.SALES_INVOICE, mapper.readTree("""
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
                """));
    }

    @Test
    void storedCustomerPartyRequiresNameAddressAndIdentifier() throws Exception {
        ValidationException exception = assertThrows(ValidationException.class, () -> validator.validateStoredCustomer(
                DocumentFamily.SALES_INVOICE,
                mapper.readTree("{\"profile_execution_id\":\"00000000\",\"invoice_type_code\":\"380\"}"),
                mapper.readTree("{\"party_name\":\"Buyer\"}")
        ));
        assertEquals("Name is mandatory", exception.getErrorResponse().getErrors().get("accounting_customer_party.name"));
        assertEquals("Postal address is mandatory", exception.getErrorResponse().getErrors().get("accounting_customer_party.postal_address"));
        assertEquals(
                "Buyer identifier or VAT identifier is mandatory when document is not export",
                exception.getErrorResponse().getErrors().get("accounting_customer_party")
        );
    }
}
