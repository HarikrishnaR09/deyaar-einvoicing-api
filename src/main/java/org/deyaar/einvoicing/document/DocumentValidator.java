package org.deyaar.einvoicing.document;

import tools.jackson.databind.JsonNode;
import org.deyaar.einvoicing.oracle.OracleCodeLists;
import org.deyaar.einvoicing.web.ErrorResponse;
import org.deyaar.einvoicing.web.ValidationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Currency;
import java.util.Set;
import java.util.regex.Pattern;

@Component
public class DocumentValidator {
    private static final Pattern DATE = Pattern.compile("(19|20)\\d{2}-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])");
    private static final Pattern TIME = Pattern.compile("^([01]\\d|2[0-3]):[0-5]\\d:[0-5]\\d$");
    private static final Pattern PROFILE = Pattern.compile("^[01]{8}$");
    private static final Pattern NOTE = Pattern.compile("^[\\p{L}\\p{N} \\n\\r]*$", Pattern.UNICODE_CHARACTER_CLASS);
    private static final Set<String> DISCREPANCY = Set.of(
            "DL8.61.1.A", "DL8.61.1.B", "DL8.61.1.C", "DL8.61.1.D", "DL8.61.1.E", "VD"
    );
    private static final Set<String> OUT_OF_SCOPE_TAX = Set.of("E", "O", "Z");
    private static final Set<String> SCHEME_AGENCY = Set.of("TL", "EID", "PAS", "CD", "OTH");
    private static final Pattern UAE_VAT = Pattern.compile("^1\\d{12}0(1|3)$");
    private final OracleCodeLists oracleCodes;
    private final CodeLists fixedCodes;

    public DocumentValidator() {
        this.oracleCodes = null;
        this.fixedCodes = CodeLists.builtin();
    }

    @Autowired
    public DocumentValidator(OracleCodeLists oracleCodes) {
        this.oracleCodes = oracleCodes;
        this.fixedCodes = null;
    }

    public void validate(DocumentFamily family, JsonNode body) {
        ErrorResponse errors = new ErrorResponse();
        requireText(body, "document_number", "Document number is mandatory", errors);
        requireText(body, "profile_execution_id", "Profile execution id is mandatory", errors);
        requirePattern(body, "profile_execution_id", PROFILE, "Profile execution id must be 8 digits and only contain 0 or 1", errors);
        requireText(body, "issue_date", "Invoice issue date is mandatory", errors);
        requirePattern(body, "issue_date", DATE, "Invoice issue date must be in the format yyyy-MM-dd", errors);
        if (text(body, "issue_time") != null) {
            requirePattern(body, "issue_time", TIME, "Invoice issue time must be in the format HH:mm:ss", errors);
        }
        requireText(body, "document_currency_code", "Document currency code is mandatory", errors);
        requireCurrency(body, "document_currency_code", "Document currency code must be a valid currency code", errors);
        requireCurrency(body, "tax_currency_code", "Tax currency code must be a valid currency code", errors);
        validateNote(body, errors);
        String typeCode = text(body, family.typeField());
        if (typeCode == null) {
            errors.addError(family.typeField(), family.creditNote()
                    ? "Credit note type code is mandatory"
                    : "Invoice type code is mandatory");
        } else if (!family.accepts(typeCode)) {
            errors.addError(family.typeField(), "Type code is not valid for this document");
        }
        if (!family.creditNote()) {
            if (text(body, "due_date") != null) {
                requirePattern(body, "due_date", DATE, "due_date must be in the format yyyy-MM-dd", errors);
            }
        } else {
            validateCreditNote(body, errors);
        }
        validateLines(body, errors);
        if (family.purchase()) {
            if (text(body.path("accounting_customer_party"), "endpoint_id") == null) {
                errors.addError("accounting_customer_party.endpoint_id", "Buyer endpoint id is mandatory");
            }
        } else if (text(body, "customer_erp_id") == null && text(body.path("accounting_customer_party"), "erp_id") == null) {
            errors.addError("customer_erp_id", "Customer ERP id is mandatory");
        }
        validatePaymentMeans(family, body, errors);
        validateProfile(family, body, text(body, "profile_execution_id"), errors);
        validateStoredRules(family, body, typeCode, errors);
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
    }

    private void validateCreditNote(JsonNode body, ErrorResponse errors) {
        String discrepancy = text(body, "discrepancy_response");
        if (discrepancy == null) {
            discrepancy = text(body, "reason_code");
        }
        if (discrepancy == null) {
            errors.addError("discrepancy_response", "Discrepancy response is mandatory");
            return;
        }
        if (!DISCREPANCY.contains(discrepancy)) {
            errors.addError("discrepancy_response", "Discrepancy response must be a valid discrepancy response code");
        }
        boolean hasReference = false;
        JsonNode references = body.get("billing_reference");
        if (references != null && references.isArray()) {
            for (JsonNode reference : references) {
                if (text(reference, "id") != null || text(reference, "issue_date") != null) {
                    hasReference = true;
                }
            }
        }
        if ("VD".equalsIgnoreCase(discrepancy) && hasReference) {
            errors.addError("billing_reference", "Billing reference must not be provided when discrepancy response is VD");
        }
        if (discrepancy != null && !"VD".equalsIgnoreCase(discrepancy) && !hasReference) {
            errors.addError("billing_reference", "BillingReference is mandatory");
        }
    }

    private void validateLines(JsonNode body, ErrorResponse errors) {
        JsonNode lines = body.get("document_lines");
        if (lines == null || !lines.isArray() || lines.isEmpty()) {
            errors.addError("document_lines", "At least one document line is required");
            return;
        }
        for (int i = 0; i < lines.size(); i++) {
            JsonNode line = lines.get(i);
            String path = "document_lines[" + i + "]";
            if (line.get("quantity") == null || line.get("quantity").isNull()) {
                errors.addError(path + ".quantity", "quantity is mandatory");
            }
            if (text(line, "unit_code") == null) {
                errors.addError(path + ".unit_code", "Unit code is mandatory");
            }
            if (text(line, "description") == null) {
                errors.addError(path + ".description", "Description is mandatory");
            }
            if (text(line, "name") == null) {
                errors.addError(path + ".name", "Name is mandatory");
            }
            JsonNode tax = line.get("classified_tax_category");
            if (tax == null || tax.isNull()) {
                errors.addError(path + ".classified_tax_category", "Classified tax category is mandatory");
            } else {
                validateTax(tax, path + ".classified_tax_category", errors);
            }
            if (line.get("price") == null || line.get("price").isNull()) {
                errors.addError(path + ".price", "Price is mandatory");
            } else if (line.path("price").get("base_amount") == null || line.path("price").get("base_amount").isNull()) {
                errors.addError(path + ".price.base_amount", "Base amount is mandatory");
            }
        }
    }

    private void validateTax(JsonNode tax, String path, ErrorResponse errors) {
        String category = text(tax, "id");
        if (category == null) {
            errors.addError(path + ".id", "Tax category must be valid");
            return;
        }
        if (!Set.of("S", "Z", "E", "O", "AE", "N").contains(category)) {
            errors.addError(path + ".id", "Tax category must be valid");
        }
        if ("E".equals(category) && text(tax, "tax_exemption_reason_code") == null) {
            errors.addError(path + ".tax_exemption_reason_code", "Tax exemption reason code is mandatory");
        }
    }

    public void validateStoredCustomer(DocumentFamily family, JsonNode body, JsonNode party) {
        ErrorResponse errors = new ErrorResponse();
        if (party == null || party.isNull() || !party.isObject()) {
            errors.addError("accounting_customer_party", "Buyer party is mandatory when document is not export");
            throw new ValidationException(errors);
        }
        validateParty(party, "accounting_customer_party", errors);
        if (!export(text(body, "profile_execution_id"))) {
            boolean identified = text(party, "company_id") != null
                    || text(party, "party_identification_id") != null
                    || text(party, "tin") != null
                    || text(party.path("party_tax_scheme"), "company_id") != null;
            if (!identified) {
                errors.addError(
                        "accounting_customer_party",
                        "Buyer identifier or VAT identifier is mandatory when document is not export"
                );
            }
        }
        if ("480".equals(text(body, family.typeField())) && text(party, "company_id") == null) {
            errors.addError(
                    "accounting_customer_party.company_id",
                    "Buyer legal registration identifier is mandatory for out of scope invoices"
            );
        }
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
    }

    private void validateParty(JsonNode party, String path, ErrorResponse errors) {
        if (text(party, "name") == null) {
            errors.addError(path + ".name", "Name is mandatory");
        }
        JsonNode address = party.get("postal_address");
        if (address == null || address.isNull() || !address.isObject()) {
            errors.addError(path + ".postal_address", "Postal address is mandatory");
        } else {
            requireAddress(address, path + ".postal_address", true, errors);
        }
        String scheme = text(party, "scheme_agency_id");
        if (scheme != null && !SCHEME_AGENCY.contains(scheme.toUpperCase())) {
            errors.addError(path + ".scheme_agency_id", "Scheme agency id must be one of the allowed values");
        }
        if (scheme != null && text(party, "company_id") == null) {
            errors.addError(path + ".company_id", "Registration number is mandatory when registration type is provided");
        }
        if ("TL".equalsIgnoreCase(scheme) && text(party, "authority_name") == null) {
            errors.addError(path + ".authority_name", "Authority name is mandatory when registration type is Trade license");
        }
        if ("PAS".equalsIgnoreCase(scheme) && text(party, "passport_issuing_country_code") == null) {
            errors.addError(
                    path + ".passport_issuing_country_code",
                    "Passport issuing country code is mandatory when registration type is Passport"
            );
        }
        JsonNode tax = party.get("party_tax_scheme");
        if (tax != null && !tax.isNull() && tax.isObject()) {
            String companyId = text(tax, "company_id");
            String taxScheme = text(tax, "tax_scheme");
            if (companyId != null || taxScheme != null) {
                if (companyId == null) {
                    errors.addError(
                            path + ".party_tax_scheme.company_id",
                            "Company Id under party tax scheme is mandatory when VAT details are provided"
                    );
                } else if (!UAE_VAT.matcher(companyId).matches()) {
                    errors.addError(path + ".party_tax_scheme.company_id", vatMessage(companyId));
                }
                if (taxScheme == null) {
                    errors.addError(
                            path + ".party_tax_scheme.tax_scheme",
                            "Tax scheme under party tax scheme is mandatory when VAT details are provided"
                    );
                } else if (!"VAT".equalsIgnoreCase(taxScheme)) {
                    errors.addError(path + ".party_tax_scheme.tax_scheme", "Tax scheme must be VAT");
                }
            }
        }
    }

    private void requireAddress(JsonNode address, String path, boolean countryName, ErrorResponse errors) {
        if (text(address, "street_name") == null) {
            errors.addError(path + ".street_name", "Street name is mandatory");
        }
        if (text(address, "city_name") == null) {
            errors.addError(path + ".city_name", "City name is mandatory");
        }
        if (text(address, "country_subentity") == null) {
            errors.addError(path + ".country_subentity", "Country subentity is mandatory");
        }
        if (text(address, "country_code") == null) {
            errors.addError(path + ".country_code", "Country code is mandatory");
        }
        if (countryName && text(address, "country") == null) {
            errors.addError(path + ".country", "Country is mandatory");
        }
    }

    private String vatMessage(String companyId) {
        if (companyId.length() != 15) {
            return "VAT number must be exactly 15 characters long";
        }
        if (!companyId.matches("^\\d+$")) {
            return "VAT must contain only numbers";
        }
        return "VAT must start with 1 and end with 01 or 03";
    }

    private boolean export(String profile) {
        return profile != null && profile.length() == 8 && profile.charAt(7) == '1';
    }

    private void validatePaymentMeans(DocumentFamily family, JsonNode body, ErrorResponse errors) {
        JsonNode means = body.get("payment_means");
        String profile = text(body, "profile_execution_id");
        boolean optional = family.creditNote() || (profile != null && profile.length() == 8 && profile.charAt(1) == '1');
        if (!optional && (means == null || means.isNull() || (means.isArray() && means.isEmpty()))) {
            errors.addError("payment_means", "At least one payment means is mandatory");
        }
        if (means == null || means.isNull()) {
            return;
        }
        if (means.isObject()) {
            validateOnePayment(means, "payment_means", errors);
            return;
        }
        if (!means.isArray()) {
            return;
        }
        for (int i = 0; i < means.size(); i++) {
            validateOnePayment(means.get(i), "payment_means[" + i + "]", errors);
        }
    }

    private void validateOnePayment(JsonNode means, String path, ErrorResponse errors) {
        String code = text(means, "payment_means_code");
        if (code == null) {
            errors.addError(path + ".payment_means_code", "Payment means code is mandatory");
            return;
        }
        String detail = lists().paymentDetail(code);
        if (detail == null) {
            errors.addError(path + ".payment_means_code", "Payment means code must be one of the allowed values");
            return;
        }
        boolean account = text(means.path("payee_financial_account"), "id") != null
                || text(means, "payee_financial_account") != null;
        boolean card = text(means.path("card_account"), "primary_account_number_id") != null
                || text(means.path("card_account"), "network_id") != null;
        boolean mandate = text(means.path("payment_mandate"), "payer_financial_account_id") != null;
        if ("ACCOUNT".equals(detail) && (text(means.path("payee_financial_account"), "id") == null || card || mandate)) {
            errors.addError(path + ".payee_financial_account.id", "Credit transfer requires an account id and no card or mandate");
        }
        if ("CARD".equals(detail) && (text(means.path("card_account"), "primary_account_number_id") == null
                || text(means.path("card_account"), "network_id") == null || account || mandate)) {
            errors.addError(path + ".card_account", "Card payment requires a primary account number and network id");
        }
        if ("MANDATE".equals(detail) && (text(means.path("payment_mandate"), "payer_financial_account_id") == null || account || card)) {
            errors.addError(path + ".payment_mandate.payer_financial_account_id", "Direct debit requires a payer account id");
        }
        if ("NONE".equals(detail) && (account || card || mandate)) {
            errors.addError(path, "This payment means cannot include an account, card, or mandate");
        }
    }

    private void validateProfile(DocumentFamily family, JsonNode body, String profile, ErrorResponse errors) {
        if (profile == null || !PROFILE.matcher(profile).matches()) {
            return;
        }
        if (profile.charAt(0) == '1') {
            String beneficiary = text(body.path("buyer_customer_party"), "id");
            if (beneficiary == null) {
                errors.addError("buyer_customer_party.id", "Buyer customer party id is mandatory for Free Trade Zone");
            } else if (!beneficiary.matches("^[A-Za-z0-9]+$")) {
                errors.addError("buyer_customer_party.id", "Buyer customer party id must contain only alphanumeric values");
            }
        }
        if (profile.charAt(3) == '1' && (body.get("invoice_period") == null || body.get("invoice_period").isNull())) {
            errors.addError("invoice_period", "Invoice period is mandatory for Summary Invoice transaction type");
        }
        String frequency = text(body.path("invoice_period"), "description");
        if (frequency != null) {
            CodeLists.Frequency known = lists().frequency(frequency);
            if (known == null) {
                errors.addError("invoice_period.description", "Billing frequency is not valid");
            } else if (known.requiresNote() && text(body, "note") == null) {
                errors.addError("note", "A note is required when the billing frequency is Others");
            }
        }
        String start = text(body.path("invoice_period"), "start_date");
        String end = text(body.path("invoice_period"), "end_date");
        if (profile.charAt(3) == '1' && start == null && end == null) {
            errors.addError("invoice_period", "Invoice period is mandatory for Summary Invoice transaction type");
        }
        if (start != null && end != null && start.compareTo(end) > 0) {
            errors.addError("invoice_period.end_date", "Invoice period end date must be on or after the start date");
        }
        if (profile.charAt(5) == '1' && text(body.path("seller_supplier_party"), "id") == null) {
            errors.addError("seller_supplier_party.id", "Seller supplier party id is mandatory for a disclosed agent");
        }
        if (profile.charAt(6) == '1' && (body.get("delivery") == null || body.get("delivery").isNull())) {
            errors.addError("delivery", "Delivery information is required for E-commerce supplies");
        }
        if (profile.charAt(7) == '1') {
            JsonNode delivery = body.get("delivery");
            if (delivery == null || delivery.isNull()) {
                errors.addError("delivery", "Delivery information is required for export documents");
            } else {
                JsonNode address = delivery.path("delivery_location").path("address");
                if (address.isMissingNode() || address.isNull()) {
                    errors.addError("delivery.delivery_location.address", "Delivery location address is mandatory");
                } else if ("AE".equalsIgnoreCase(text(address, "country_code"))) {
                    errors.addError(
                            "delivery.delivery_location.address.country_code",
                            "Country code cannot be AE when transaction type exports is selected"
                    );
                }
            }
        }
        if (family.purchase()) {
            String endpoint = text(body.path("accounting_supplier_party"), "endpoint_id");
            if (endpoint == null) {
                errors.addError("accounting_supplier_party.endpoint_id", "Supplier endpoint id is mandatory");
            }
        }
    }

    private void validateStoredRules(DocumentFamily family, JsonNode body, String typeCode, ErrorResponse errors) {
        String profile = text(body, "profile_execution_id");
        boolean margin = profile != null && profile.length() == 8 && profile.charAt(2) == '1';
        JsonNode lines = body.get("document_lines");
        int categorized = 0;
        int notExempt = 0;
        if (lines != null && lines.isArray()) {
            for (int i = 0; i < lines.size(); i++) {
                String path = "document_lines[" + i + "]";
                JsonNode tax = lines.get(i).path("classified_tax_category");
                String category = text(tax, "id");
                if (category != null) {
                    categorized++;
                    CodeLists.Tax rule = lists().tax(category);
                    if (rule != null && !rule.exemptOrOutOfScope()) {
                        notExempt++;
                    }
                    validateTaxRule(tax, path + ".classified_tax_category", false, errors);
                    if (margin && rule != null && !rule.marginScheme()) {
                        errors.addError(path + ".classified_tax_category.id", "Margin scheme allows only the margin-scheme tax category");
                    }
                    String nature = text(lines.get(i).path("commodity_classification"), "nature_code");
                    if (rule != null && rule.requiresGoods() && !lists().goods(nature)) {
                        errors.addError(path + ".commodity_classification.nature_code", "Reverse charge requires a known goods or service code");
                    }
                    if (rule != null && !rule.requiresGoods() && nature != null && lists().checksGoods()) {
                        errors.addError(path + ".commodity_classification.nature_code", "Goods or service code is only allowed for reverse charge");
                    }
                }
                validateAdjustments(lines.get(i).get("charges"), path + ".charges", true, errors);
                validateAdjustments(lines.get(i).get("allowances"), path + ".allowances", false, errors);
            }
        }
        validateAdjustments(body.get("charges"), "charges", true, errors);
        validateAdjustments(body.get("allowances"), "allowances", false, errors);
        if (("380".equals(typeCode) || "381".equals(typeCode)) && categorized > 0 && notExempt == 0) {
            errors.addError("document_lines", "Commercial invoice cannot contain only exempt or out of scope lines");
        }
        if ("480".equals(typeCode) || (family == DocumentFamily.SALES_CREDIT_NOTE && "81".equals(typeCode))) {
            validateOutOfScope(body, errors, "480".equals(typeCode) ? "invoice type code 480" : "credit note type code 81");
        }
        if (profile != null && profile.length() == 8 && (profile.charAt(6) == '1' || profile.charAt(7) == '1')) {
            JsonNode address = body.path("delivery").path("delivery_location").path("address");
            if (text(address, "street_name") == null || text(address, "city_name") == null
                    || text(address, "country_subentity") == null || text(address, "country_code") == null) {
                errors.addError("delivery.delivery_location.address", "Delivery address is required for this transaction type");
            }
        }
    }

    private void validateTaxRule(JsonNode tax, String path, boolean documentLevel, ErrorResponse errors) {
        String category = text(tax, "id");
        CodeLists.Tax rule = lists().tax(category);
        if (rule == null) {
            errors.addError(path + ".id", "Tax category must be valid");
            return;
        }
        if (documentLevel && !rule.allowedOnDocument()) {
            errors.addError(path + ".id", "This tax category is not allowed on a document charge or allowance");
        }
        Double percent = number(tax, "percent");
        if ("EXACT".equals(rule.rateRule()) && (percent == null || Double.compare(percent, rule.exactPercent()) != 0)) {
            errors.addError(path + ".percent", "Standard rated tax percent must be 5");
        }
        if ("ZERO".equals(rule.rateRule()) && percent != null && percent != 0) {
            errors.addError(path + ".percent", "This tax category must be 0 percent");
        }
        if ("POSITIVE".equals(rule.rateRule()) && (percent == null || percent <= 0)) {
            errors.addError(path + ".percent", "Margin scheme tax percent must be greater than 0");
        }
        String exemption = text(tax, "tax_exemption_reason_code");
        String reason = text(tax, "tax_exemption_reason");
        if ("NONE".equals(rule.exemptionMode()) && (exemption != null || reason != null)) {
            errors.addError(path + ".tax_exemption_reason_code", "This tax category cannot have an exemption reason");
        }
        if ("REQUIRED".equals(rule.exemptionMode()) && !lists().exemption(category, exemption)) {
            errors.addError(path + ".tax_exemption_reason_code", "Tax exemption reason code is not valid");
        }
    }

    private void validateAdjustments(JsonNode rows, String path, boolean charge, ErrorResponse errors) {
        if (rows == null || !rows.isArray()) {
            return;
        }
        for (int i = 0; i < rows.size(); i++) {
            JsonNode row = rows.get(i);
            String item = path + "[" + i + "]";
            String reason = text(row, "reason");
            String code = text(row, "reason_code");
            if (reason == null && (code == null || (charge ? !lists().chargeReason(code) : !lists().allowanceReason(code)))) {
                errors.addError(item + ".reason_code", charge ? "Charge reason is not valid" : "Allowance reason is not valid");
            }
            if (row.get("tax_category") != null && !row.get("tax_category").isNull()) {
                validateTaxRule(row.get("tax_category"), item + ".tax_category", !item.contains("document_lines"), errors);
            }
        }
    }

    private CodeLists lists() {
        return oracleCodes == null ? fixedCodes : oracleCodes.get();
    }

    private Double number(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.asText().isBlank()) {
            return null;
        }
        return value.asDouble();
    }

    private void validateOutOfScope(JsonNode body, ErrorResponse errors, String label) {
        String profile = text(body, "profile_execution_id");
        if (profile != null && profile.length() == 8
                && (profile.charAt(1) == '1' || profile.charAt(2) == '1' || profile.charAt(3) == '1')) {
            errors.addError(
                    "profile_execution_id",
                    "For " + label + ", transaction type cannot be summary invoice, deemed supply, or margin scheme"
            );
        }
        JsonNode lines = body.get("document_lines");
        if (lines != null && lines.isArray()) {
            for (int i = 0; i < lines.size(); i++) {
                JsonNode tax = lines.get(i).path("classified_tax_category");
                String category = text(tax, "id");
                if (category != null && !OUT_OF_SCOPE_TAX.contains(category)) {
                    errors.addError(
                            "document_lines[" + i + "].classified_tax_category.id",
                            "For " + label + ", tax category must be E, O, or Z"
                    );
                }
            }
        }
    }

    private void validateNote(JsonNode body, ErrorResponse errors) {
        JsonNode note = body.get("note");
        if (note == null || note.isNull()) {
            return;
        }
        String value = note.asText();
        if (!value.isEmpty() && value.trim().isEmpty()) {
            errors.addError("note", "Note cannot be only whitespace");
        }
        if (value.length() > 1000) {
            errors.addError("note", "Note cannot be more than 1000 characters");
        }
        if (!NOTE.matcher(value).matches()) {
            errors.addError("note", "Note can only contain letters, numbers, and spaces");
        }
    }

    private void requireText(JsonNode body, String field, String message, ErrorResponse errors) {
        if (text(body, field) == null) {
            errors.addError(field, message);
        }
    }

    private void requirePattern(JsonNode body, String field, Pattern pattern, String message, ErrorResponse errors) {
        String value = text(body, field);
        if (value != null && !pattern.matcher(value).matches()) {
            errors.addError(field, message);
        }
    }

    private void requireCurrency(JsonNode body, String field, String message, ErrorResponse errors) {
        String value = text(body, field);
        if (value == null) {
            return;
        }
        try {
            Currency.getInstance(value);
        } catch (IllegalArgumentException exception) {
            errors.addError(field, message);
        }
    }

    public static String text(JsonNode node, String field) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String text = value.asText().trim();
        return text.isEmpty() ? null : text;
    }
}
