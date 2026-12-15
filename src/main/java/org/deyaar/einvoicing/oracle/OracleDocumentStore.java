package org.deyaar.einvoicing.oracle;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import org.deyaar.einvoicing.document.DocumentFamily;
import org.deyaar.einvoicing.document.DocumentValidator;
import org.deyaar.einvoicing.document.PurchaseListFilter;
import org.deyaar.einvoicing.web.MasterNotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class OracleDocumentStore implements DocumentStore {
    private final DataSource dataSource;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public OracleDocumentStore(DataSource dataSource, JdbcTemplate jdbc, ObjectMapper mapper) {
        this.dataSource = dataSource;
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    private static final String LEGAL_ENTITY_COLUMNS = "endpoint_id, endpoint_scheme_id, party_name, profile_id, "
            + "street_name, additional_street_name, city_name, postal_zone, country_subentity, address_line, "
            + "country, country_code, tax_company_id, tax_scheme, tin, scheme_agency_id, company_id, "
            + "company_scheme_id, authority_name, passport_issuing_country, company_legal_form, contact_name, "
            + "email, telephone, logo_url, CAST(NULL AS VARCHAR2(100)) party_identification_id, "
            + "CAST(NULL AS VARCHAR2(20)) party_id_scheme_id";

    private static final String PARTY_COLUMNS = "endpoint_id, endpoint_scheme_id, party_name, profile_id, "
            + "street_name, additional_street_name, city_name, postal_zone, country_subentity, address_line, "
            + "country, country_code, tax_company_id, tax_scheme, tin, scheme_agency_id, company_id, "
            + "company_scheme_id, authority_name, passport_issuing_country, company_legal_form, contact_name, "
            + "email, telephone, logo_url, party_identification_id, party_id_scheme_id";

    @Override
    public JsonNode customerParty(String legalEntityErpId, JsonNode body) {
        LocalDateTime issue = issueAt(body);
        String customerErpId = partyId(body, "customer_erp_id", "accounting_customer_party");
        return jdbc.query(
                "SELECT " + PARTY_COLUMNS + " FROM customer WHERE legal_entity_erp_id = ? AND erp_id = ? "
                        + "AND applicable_start <= ? AND (applicable_end IS NULL OR ? < applicable_end)",
                result -> {
                    if (!result.next()) {
                        throw new MasterNotFoundException("customer_erp_id", customerErpId);
                    }
                    return party(result);
                },
                legalEntityErpId,
                customerErpId,
                Timestamp.valueOf(issue),
                Timestamp.valueOf(issue)
        );
    }

    private JsonNode customerPartyById(String customerId) {
        return jdbc.query(
                "SELECT " + PARTY_COLUMNS + " FROM customer WHERE id = ?",
                result -> result.next() ? party(result) : mapper.createObjectNode(),
                customerId
        );
    }

    @Override
    public JsonNode supplierParty(String legalEntityErpId, JsonNode body) {
        LocalDateTime issue = issueAt(body);
        String supplierErpId = partyId(body, "supplier_erp_id", "accounting_supplier_party");
        return jdbc.query(
                "SELECT " + LEGAL_ENTITY_COLUMNS + " FROM supplier WHERE legal_entity_erp_id = ? AND erp_id = ? "
                        + "AND applicable_start <= ? AND (applicable_end IS NULL OR ? < applicable_end)",
                result -> {
                    if (!result.next()) {
                        throw new MasterNotFoundException("supplier_erp_id", supplierErpId);
                    }
                    return party(result);
                },
                legalEntityErpId,
                supplierErpId,
                Timestamp.valueOf(issue),
                Timestamp.valueOf(issue)
        );
    }

    @Override
    public JsonNode legalEntityParty(String legalEntityErpId, JsonNode body) {
        LocalDateTime issue = issueAt(body);
        return jdbc.query(
                "SELECT " + LEGAL_ENTITY_COLUMNS + " FROM legal_entity WHERE erp_id = ? "
                        + "AND applicable_start <= ? AND (applicable_end IS NULL OR ? < applicable_end)",
                result -> {
                    if (!result.next()) {
                        throw new MasterNotFoundException("legal_entity_erp_id", legalEntityErpId);
                    }
                    return party(result);
                },
                legalEntityErpId,
                Timestamp.valueOf(issue),
                Timestamp.valueOf(issue)
        );
    }

    private JsonNode supplierPartyById(String supplierId) {
        return jdbc.query(
                "SELECT " + LEGAL_ENTITY_COLUMNS + " FROM supplier WHERE id = ?",
                result -> result.next() ? party(result) : mapper.createObjectNode(),
                supplierId
        );
    }

    private JsonNode legalEntityPartyById(String legalEntityId) {
        return jdbc.query(
                "SELECT " + LEGAL_ENTITY_COLUMNS + " FROM legal_entity WHERE id = ?",
                result -> result.next() ? party(result) : mapper.createObjectNode(),
                legalEntityId
        );
    }

    public String saveReceivedPurchase(JsonNode document) {
        ObjectNode payload = (ObjectNode) document.deepCopy();
        if (!payload.hasNonNull("uuid") && payload.hasNonNull("id")) {
            payload.put("uuid", payload.get("id").asText());
        }
        payload.remove("id");
        return callSave(DocumentFamily.PURCHASE_INVOICE, payload);
    }

    public int writeBack(DocumentFamily family, JsonNode document) {
        String documentUuid = DocumentValidator.text(document, "uuid");
        if (documentUuid == null) {
            documentUuid = DocumentValidator.text(document, "id");
        }
        if (documentUuid == null) {
            return 0;
        }
        String uuid = documentUuid;
        JsonNode peppol = document.path("meta_info").path("peppol_status");
        int updated = jdbc.update(
                "UPDATE " + family.table() + " SET uuid = NVL(?, uuid), "
                        + "line_extension_amount = NVL(?, line_extension_amount), "
                        + "tax_exclusive_amount = NVL(?, tax_exclusive_amount), "
                        + "tax_amount = NVL(?, tax_amount), "
                        + "tax_inclusive_amount = NVL(?, tax_inclusive_amount), "
                        + "payable_amount = NVL(?, payable_amount), "
                        + "peppol_participant_status = NVL(?, peppol_participant_status), "
                        + "peppol_fta_status = NVL(?, peppol_fta_status), "
                        + "peppol_overall_status = NVL(?, peppol_overall_status), "
                        + "submission_status = 'Success' WHERE uuid = ?",
                statement -> {
                    statement.setString(1, uuid);
                    setDecimal(statement, 2, decimal(document, "line_extension_amount"));
                    setDecimal(statement, 3, decimal(document, "tax_exclusive_amount"));
                    setDecimal(statement, 4, decimal(document, "tax_amount"));
                    setDecimal(statement, 5, decimal(document, "tax_inclusive_amount"));
                    setDecimal(statement, 6, decimal(document, "payable_amount"));
                    statement.setString(7, DocumentValidator.text(peppol, "participant_status"));
                    statement.setString(8, DocumentValidator.text(peppol, "fta_status"));
                    statement.setString(9, DocumentValidator.text(peppol, "overall_status"));
                    statement.setString(10, uuid);
                }
        );
        if (updated > 0 && peppol.has("validation_results")) {
            String documentId = jdbc.query(
                    "SELECT id FROM " + family.table() + " WHERE uuid = ?",
                    result -> result.next() ? result.getString(1) : null,
                    uuid
            );
            if (documentId != null) {
                replaceErrors(family, documentId, "PEPPOL", peppolMessages(peppol.get("validation_results")));
            }
        }
        if (updated > 0 && document.has("tax_breakdown") && document.get("tax_breakdown").isArray()) {
            replaceTaxBreakdown(family, documentUuid, document.get("tax_breakdown"));
        }
        return updated;
    }

    private void replaceTaxBreakdown(DocumentFamily family, String uuid, JsonNode rows) {
        String id = jdbc.query(
                "SELECT id FROM " + family.table() + " WHERE uuid = ?",
                result -> result.next() ? result.getString(1) : null,
                uuid
        );
        if (id == null) {
            return;
        }
        jdbc.update("DELETE FROM " + family.table() + "_tax_breakdown WHERE document_id = ?", id);
        int sequence = 1;
        for (JsonNode row : rows) {
            String category = DocumentValidator.text(row, "tax_category_code");
            if (category == null) {
                continue;
            }
            jdbc.update(
                    "INSERT INTO " + family.table() + "_tax_breakdown "
                            + "(document_id, break_seq, tax_category_code, tax_percentage, taxable_amount, tax_amount) "
                            + "VALUES (?, ?, ?, ?, ?, ?)",
                    id,
                    sequence++,
                    category,
                    decimal(row, "tax_percentage"),
                    decimal(row, "taxable_amount"),
                    decimal(row, "tax_amount")
            );
        }
    }

    private void setDecimal(PreparedStatement statement, int index, java.math.BigDecimal value) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.NUMERIC);
        } else {
            statement.setBigDecimal(index, value);
        }
    }

    private java.math.BigDecimal decimal(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.asText().isBlank()) {
            return null;
        }
        return value.decimalValue();
    }

    private ObjectNode party(ResultSet result) throws SQLException {
        ObjectNode party = mapper.createObjectNode();
        putText(party, "endpoint_id", result.getString("endpoint_id"));
        putText(party, "endpoint_scheme_id", result.getString("endpoint_scheme_id"));
        putText(party, "party_name", result.getString("party_name"));
        putText(party, "profile_id", result.getString("profile_id"));
        putText(party, "tin", result.getString("tin"));
        putText(party, "scheme_agency_id", result.getString("scheme_agency_id"));
        putText(party, "company_id", result.getString("company_id"));
        putText(party, "company_scheme_id", result.getString("company_scheme_id"));
        putText(party, "authority_name", result.getString("authority_name"));
        putText(party, "passport_issuing_country_code", result.getString("passport_issuing_country"));
        putText(party, "company_legal_form", result.getString("company_legal_form"));
        putText(party, "name", result.getString("contact_name"));
        putText(party, "email", result.getString("email"));
        putText(party, "telephone", result.getString("telephone"));
        putText(party, "logo_url", result.getString("logo_url"));
        putText(party, "party_identification_id", result.getString("party_identification_id"));
        putText(party, "party_identification_scheme_id", result.getString("party_id_scheme_id"));
        ObjectNode address = party.putObject("postal_address");
        putText(address, "street_name", result.getString("street_name"));
        putText(address, "additional_street_name", result.getString("additional_street_name"));
        putText(address, "city_name", result.getString("city_name"));
        putText(address, "postal_zone", result.getString("postal_zone"));
        putText(address, "country_subentity", result.getString("country_subentity"));
        putText(address, "address_line", result.getString("address_line"));
        putText(address, "country", result.getString("country"));
        putText(address, "country_code", result.getString("country_code"));
        String taxCompanyId = blankToNull(result.getString("tax_company_id"));
        String taxScheme = blankToNull(result.getString("tax_scheme"));
        if (taxCompanyId != null || taxScheme != null) {
            ObjectNode tax = party.putObject("party_tax_scheme");
            putText(tax, "company_id", taxCompanyId);
            putText(tax, "tax_scheme", taxScheme);
        }
        return party;
    }

    private void putText(ObjectNode node, String field, String value) {
        String text = blankToNull(value);
        if (text != null) {
            node.put(field, text);
        }
    }

    private String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    @Override
    public SaveResult save(DocumentFamily family, String legalEntityErpId, JsonNode body) {
        LocalDateTime issue = issueAt(body);
        String profileId = legalEntityProfile(legalEntityErpId, issue);
        ObjectNode payload = (ObjectNode) body.deepCopy();
        payload.put("legal_entity_erp_id", legalEntityErpId);
        if (family == DocumentFamily.PURCHASE_INVOICE && !payload.path("accounting_customer_party").path("endpoint_id").isTextual()) {
            JsonNode legalEntity = legalEntityParty(legalEntityErpId, body);
            ObjectNode buyer = payload.putObject("accounting_customer_party");
            if (legalEntity.hasNonNull("endpoint_id")) {
                buyer.put("endpoint_id", legalEntity.get("endpoint_id").asText());
            }
        }
        if (family.purchase()) {
            String supplierErpId = supplierErpIdOrNull(
                    legalEntityErpId,
                    DocumentValidator.text(body.path("accounting_supplier_party"), "endpoint_id"),
                    issue
            );
            if (supplierErpId != null) {
                payload.put("supplier_erp_id", supplierErpId);
            }
        } else {
            String customerErpId = partyId(body, "customer_erp_id", "accounting_customer_party");
            requireVersion("customer", legalEntityErpId, customerErpId, issue, "customer_erp_id");
            payload.put("customer_erp_id", customerErpId);
        }
        copyOptional(payload, body, "tax_representative_erp_id", "tax_representative_party");
        copyOptional(payload, body, "payee_erp_id", "payee_party");
        if (payload.has("tax_representative_erp_id")) {
            requireVersion("tax_representative", legalEntityErpId, payload.get("tax_representative_erp_id").asText(), issue, "tax_representative_erp_id");
        }
        if (payload.has("payee_erp_id")) {
            requireVersion("payee", legalEntityErpId, payload.get("payee_erp_id").asText(), issue, "payee_erp_id");
        }
        String replacedUuid = family.purchase()
                ? null
                : rejectedUuid(family, legalEntityErpId, DocumentValidator.text(body, "document_number"));
        String documentId = callSave(family, payload);
        return new SaveResult(documentId, profileId, replacedUuid);
    }

    private String rejectedUuid(DocumentFamily family, String legalEntityErpId, String documentNumber) {
        if (documentNumber == null) {
            return null;
        }
        List<String> uuids = jdbc.query(
                "SELECT uuid FROM " + family.table() + " WHERE legal_entity_erp_id = ? AND document_number = ? "
                        + "AND uuid IS NOT NULL AND ("
                        + "(submission_status = 'Success' AND UPPER(peppol_overall_status) IN ('REJECTED', 'VALIDATION_FAILED')) "
                        + "OR submission_status = 'Failed')",
                (ResultSet result, int row) -> result.getString("uuid"),
                legalEntityErpId,
                documentNumber
        );
        return uuids.isEmpty() ? null : uuids.get(0);
    }

    @Override
    public Optional<JsonNode> find(DocumentFamily family, String legalEntityErpId, String documentNumber) {
        String typeColumn = family.creditNote() ? "credit_note_type_code" : "invoice_type_code";
        String sql = "SELECT id, legal_entity_erp_id, document_number, profile_execution_id, issue_date, "
                + typeColumn + " AS type_code, document_currency_code, note, submission_status, "
                + errorSummary(family.table(), "id") + " AS submission_errors, uuid "
                + "FROM " + family.table() + " WHERE legal_entity_erp_id = ? AND document_number = ?";
        return jdbc.query(sql, (ResultSet result, int row) -> rowToJson(result, family), legalEntityErpId, documentNumber)
                .stream()
                .findFirst();
    }

    @Override
    public JsonNode dashboard(String legalEntityErpId) {
        ObjectNode response = mapper.createObjectNode();
        response.put("legal_entity_erp_id", legalEntityErpId);
        response.set("ar", statusSummary("sales_invoice", legalEntityErpId));
        response.set("ap", statusSummary("purchase_invoice", legalEntityErpId));
        return response;
    }

    private ObjectNode statusSummary(String table, String legalEntityErpId) {
        ObjectNode summary = mapper.createObjectNode();
        ObjectNode submission = statusCounts(table, "submission_status", legalEntityErpId);
        summary.set("submission_status", submission);
        summary.set("peppol_overall_status", statusCounts(table, "peppol_overall_status", legalEntityErpId));
        summary.set("peppol_participant_status", statusCounts(table, "peppol_participant_status", legalEntityErpId));
        summary.set("peppol_fta_status", statusCounts(table, "peppol_fta_status", legalEntityErpId));
        int total = 0;
        var fields = submission.properties();
        for (var field : fields) {
            total += field.getValue().asInt();
        }
        summary.put("total", total);
        return summary;
    }

    private ObjectNode statusCounts(String table, String column, String legalEntityErpId) {
        String sql = "SELECT NVL(" + column + ", 'Not sent'), COUNT(*) FROM " + table
                + " WHERE legal_entity_erp_id = ? GROUP BY NVL(" + column + ", 'Not sent')";
        ObjectNode counts = mapper.createObjectNode();
        jdbc.query(sql, (ResultSet result) -> {
            while (result.next()) {
                counts.put(result.getString(1), result.getInt(2));
            }
            return null;
        }, legalEntityErpId);
        return counts;
    }

    private String purchaseDocumentSelect(DocumentFamily family) {
        String dueDate = family.creditNote() ? "h.pay_terms_due_date" : "h.due_date";
        String reason = family.creditNote() ? ", h.reason_code " : " ";
        return "SELECT h.id, h.legal_entity_erp_id, h.document_number, h.profile_execution_id, h.issue_date, "
                + "h." + family.typeField() + " AS type_code, h.document_currency_code, h.tax_currency_code, h.note, "
                + "h.buyer_customer_party_id, h.seller_supplier_party_id, "
                + "h.period_start_date, h.period_end_date, h.period_description, c.erp_id AS customer_erp_id, "
                + "h.customer_version_id, c.endpoint_id AS legal_entity_endpoint_id, "
                + "h.customer_endpoint_id, h.seller_endpoint_id, h.seller_party_name, "
                + "s.id AS supplier_version_id, s.endpoint_id AS supplier_endpoint_id, "
                + "CASE WHEN EXISTS (SELECT 1 FROM legal_entity le "
                + "JOIN PS_EINV_PO_HEADERS_ALL po ON TO_CHAR(po.SOLDTO_LE_ID) = le.erp_id "
                + "JOIN PS_EINV_POZ_SUPPLIERS_V v ON v.VENDOR_ID = po.VENDOR_ID "
                + "AND v.ATTRIBUTE7 = NVL(h.seller_endpoint_id, s.endpoint_id) "
                + "WHERE le.endpoint_id = NVL(h.customer_endpoint_id, c.endpoint_id) "
                + "AND le.applicable_end IS NULL AND po.SEGMENT1 = h.order_reference_id) "
                + "THEN 1 ELSE 0 END AS po_matched, "
                + "s.erp_id AS supplier_erp_id, " + dueDate + " AS due_date, "
                + "h.order_reference_id, h.sales_order_id, h.receipt_document_id, "
                + "h.uuid, h.source, h.submission_status, h.peppol_participant_status, h.peppol_fta_status, "
                + "h.peppol_overall_status, h.line_extension_amount, h.tax_amount, h.payable_amount, "
                + "h.document_sequence, h.tax_point_date, h.accounting_cost, h.buyer_reference, "
                + "h.despatch_document_id, h.statement_document_id, h.originator_document_id, "
                + "h.contract_document_id, h.contract_document_desc, "
                + "h.pay_terms_means_id, h.pay_terms_note, h.pay_terms_amount, h.pay_terms_due_date, "
                + "h.prepaid_amount, h.payable_rounding_amount, "
                + "h.fx_source_currency, h.fx_target_currency, h.fx_calculation_rate, "
                + "h.allowance_total_amount, h.charge_total_amount, h.tax_exclusive_amount, "
                + "h.tax_amount_in_aed, h.tax_inclusive_amount, h.payable_amount_in_aed, "
                + "h.total_item_allowances, h.total_item_charges, h.total_taxable_amount, h.total_non_taxable_amount"
                + (family.creditNote() ? "" : ", h.project_reference_id")
                + reason
                + "FROM " + family.table() + " h "
                + "LEFT JOIN legal_entity c ON c.id = h.customer_version_id "
                + "LEFT JOIN supplier s ON s.id = h.supplier_version_id ";
    }

    @Override
    public List<JsonNode> listPurchaseInvoices(String customerEndpointId) {
        return listPurchaseInvoices(customerEndpointId, PurchaseListFilter.defaults());
    }

    @Override
    public List<JsonNode> listPurchaseInvoices(String customerEndpointId, PurchaseListFilter filter) {
        return listPurchaseDocuments(DocumentFamily.PURCHASE_INVOICE, customerEndpointId, filter);
    }

    @Override
    public List<JsonNode> listPurchaseCreditNotes(String customerEndpointId) {
        return listPurchaseCreditNotes(customerEndpointId, PurchaseListFilter.defaults());
    }

    @Override
    public List<JsonNode> listPurchaseCreditNotes(String customerEndpointId, PurchaseListFilter filter) {
        return listPurchaseDocuments(DocumentFamily.PURCHASE_CREDIT_NOTE, customerEndpointId, filter);
    }

    @Override
    public List<String> listPurchaseSuppliers(DocumentFamily family, String customerEndpointId) {
        if (customerEndpointId == null || customerEndpointId.isBlank()) {
            return List.of();
        }
        return jdbc.query(
                "SELECT DISTINCT " + supplierLabelExpression() + " AS supplier_label "
                        + "FROM " + family.table() + " h "
                        + "LEFT JOIN supplier s ON s.id = h.supplier_version_id "
                        + "WHERE h.customer_endpoint_id = ? "
                        + "AND " + supplierLabelExpression() + " IS NOT NULL "
                        + "ORDER BY 1",
                (ResultSet result, int row) -> result.getString("supplier_label"),
                customerEndpointId
        );
    }

    private List<JsonNode> listPurchaseDocuments(DocumentFamily family, String customerEndpointId, PurchaseListFilter filter) {
        if (customerEndpointId == null || customerEndpointId.isBlank()) {
            return List.of();
        }
        PurchaseListFilter effective = filter == null ? PurchaseListFilter.defaults() : filter;
        List<JsonNode> documents = purchaseDocuments(family, customerEndpointId, effective);
        Map<String, List<JsonNode>> ordersByParties = new HashMap<>();
        for (JsonNode invoice : documents) {
            String customerEndpoint = firstText(invoice, "customer_endpoint_id", "legal_entity_endpoint_id");
            String sellerEndpoint = firstText(invoice, "seller_endpoint_id", "supplier_endpoint_id");
            String key = customerEndpoint + "\n" + sellerEndpoint;
            List<JsonNode> orders = ordersByParties.computeIfAbsent(
                    key, ignored -> purchaseOrdersForInvoice(customerEndpoint, sellerEndpoint));
            ArrayNode matches = mapper.createArrayNode();
            orders.forEach(matches::add);
            ((ObjectNode) invoice).set("purchase_orders", matches);
        }
        return documents;
    }

    @Override
    public boolean matchesPurchaseOrder(String documentId) {
        return matchesPurchaseOrder(DocumentFamily.PURCHASE_INVOICE, documentId);
    }

    @Override
    public boolean matchesPurchaseOrder(DocumentFamily family, String documentId) {
        List<String> poNumbers = jdbc.query(
                "SELECT h.order_reference_id FROM " + family.table() + " h WHERE h.id = ?",
                (ResultSet result, int row) -> {
                    String poNumber = result.getString("order_reference_id");
                    return poNumber == null ? "" : poNumber;
                },
                documentId
        );
        if (poNumbers.isEmpty() || poNumbers.get(0).isBlank()) {
            return false;
        }
        Integer found = jdbc.queryForObject(
                purchaseOrderMatchCount(family),
                Integer.class,
                poNumbers.get(0),
                documentId
        );
        return found != null && found > 0;
    }

    private List<JsonNode> purchaseDocuments(DocumentFamily family, String customerEndpointId, PurchaseListFilter filter) {
        StringBuilder sql = new StringBuilder(purchaseDocumentSelect(family));
        List<Object> args = new ArrayList<>();
        sql.append("WHERE h.customer_endpoint_id = ? ");
        args.add(customerEndpointId);
        List<String> statuses = filter.submissionStatuses();
        if (statuses.isEmpty()) {
            statuses = PurchaseListFilter.DEFAULT_STATUSES;
        }
        sql.append("AND h.submission_status IN (");
        appendPlaceholders(sql, statuses.size());
        sql.append(") ");
        args.addAll(statuses);
        List<String> suppliers = filter.suppliers();
        if (!suppliers.isEmpty()) {
            sql.append("AND ").append(supplierLabelExpression()).append(" IN (");
            appendPlaceholders(sql, suppliers.size());
            sql.append(") ");
            args.addAll(suppliers);
        }
        String query = filter.query();
        if (query != null) {
            String pattern = "%" + query.toUpperCase() + "%";
            sql.append("AND (")
                    .append("UPPER(h.document_number) LIKE ? OR ")
                    .append("UPPER(h.uuid) LIKE ? OR ")
                    .append("UPPER(").append(supplierLabelExpression()).append(") LIKE ?")
                    .append(") ");
            args.add(pattern);
            args.add(pattern);
            args.add(pattern);
        }
        sql.append("ORDER BY h.issue_date DESC, h.document_number");
        return jdbc.query(
                sql.toString(),
                (ResultSet result, int row) -> purchaseDocument(family, result),
                args.toArray()
        );
    }

    private static String supplierLabelExpression() {
        return "NVL(h.seller_party_name, NVL(h.seller_endpoint_id, NVL(s.erp_id, s.endpoint_id)))";
    }

    private static void appendPlaceholders(StringBuilder sql, int count) {
        for (int index = 0; index < count; index++) {
            if (index > 0) {
                sql.append(", ");
            }
            sql.append('?');
        }
    }

    private List<JsonNode> purchaseInvoices(String sql, Object... args) {
        return jdbc.query(sql, (ResultSet result, int row) -> purchaseDocument(DocumentFamily.PURCHASE_INVOICE, result), args);
    }

    @Override
    public List<JsonNode> listPurchaseOrders(String endpointId) {
        return jdbc.query(
                "SELECT po.SEGMENT1 AS po_number, s.VENDOR_NAME AS supplier_name, "
                        + "site.VENDOR_SITE_CODE AS supplier_site_code, "
                        + "TO_CHAR(po.VENDOR_ID) AS vendor_id, s.SEGMENT1 AS supplier_number, "
                        + purchaseOrderPrNumberSelect() + ", "
                        + purchaseOrderBuNameSelect() + " "
                        + "FROM PS_EINV_PO_HEADERS_ALL po "
                        + "JOIN legal_entity le ON TO_CHAR(po.SOLDTO_LE_ID) = le.erp_id AND le.applicable_end IS NULL "
                        + "LEFT JOIN PS_EINV_POZ_SUPPLIERS_V s ON s.VENDOR_ID = po.VENDOR_ID "
                        + "LEFT JOIN PS_EINV_POZ_SUPPLIER_SITES_V site ON site.VENDOR_SITE_ID = po.VENDOR_SITE_ID "
                        + "LEFT JOIN PS_EINV_BUSINESS_UNIT_STG_T bu ON bu.BU_ID = NVL(po.BILLTO_BU_ID, NVL(po.REQ_BU_ID, po.PRC_BU_ID)) "
                        + "WHERE le.endpoint_id = ? "
                        + "ORDER BY po.SEGMENT1",
                this::purchaseOrder,
                endpointId
        );
    }

    private List<JsonNode> purchaseOrdersForInvoice(String customerEndpointId, String sellerEndpointId) {
        if (customerEndpointId.isBlank() || sellerEndpointId.isBlank()) {
            return List.of();
        }
        return jdbc.query(
                "SELECT po.SEGMENT1 AS po_number, s.VENDOR_NAME AS supplier_name, "
                        + "site.VENDOR_SITE_CODE AS supplier_site_code, site.PARTY_SITE_NAME AS supplier_site_name, "
                        + "TO_CHAR(s.VENDOR_ID) AS vendor_id, s.SEGMENT1 AS supplier_number, "
                        + "po.DOCUMENT_STATUS AS document_status, po.TYPE_LOOKUP_CODE AS order_type, "
                        + "po.CURRENCY_CODE AS currency_code, TO_CHAR(po.CREATION_DATE, 'YYYY-MM-DD') AS creation_date, "
                        + purchaseOrderPrNumberSelect() + ", "
                        + purchaseOrderBuNameSelect() + ", "
                        + "(SELECT JSON_ARRAYAGG(JSON_OBJECT("
                        + "'line_number' VALUE l.LINE_NUM, "
                        + "'description' VALUE l.ITEM_DESCRIPTION, "
                        + "'quantity' VALUE l.QUANTITY, "
                        + "'unit_price' VALUE l.UNIT_PRICE"
                        + ") ORDER BY l.LINE_NUM RETURNING CLOB) "
                        + "FROM PS_EINV_PO_LINES_ALL l WHERE l.PO_HEADER_ID = po.PO_HEADER_ID) AS lines_json "
                        + "FROM legal_entity le "
                        + "JOIN PS_EINV_PO_HEADERS_ALL po ON TO_CHAR(po.SOLDTO_LE_ID) = le.erp_id "
                        + "JOIN PS_EINV_POZ_SUPPLIERS_V s ON s.VENDOR_ID = po.VENDOR_ID "
                        + "AND s.ATTRIBUTE7 = ? "
                        + "LEFT JOIN PS_EINV_POZ_SUPPLIER_SITES_V site ON site.VENDOR_SITE_ID = po.VENDOR_SITE_ID "
                        + "LEFT JOIN PS_EINV_BUSINESS_UNIT_STG_T bu ON bu.BU_ID = NVL(po.BILLTO_BU_ID, NVL(po.REQ_BU_ID, po.PRC_BU_ID)) "
                        + "WHERE le.endpoint_id = ? AND le.applicable_end IS NULL "
                        + "ORDER BY po.SEGMENT1",
                this::purchaseOrderDetails,
                sellerEndpointId,
                customerEndpointId
        );
    }

    private static String purchaseOrderPrNumberSelect() {
        return "(SELECT LISTAGG(pr_number, ', ') WITHIN GROUP (ORDER BY pr_number) "
                + "FROM (SELECT DISTINCT d.REQ_HEADER_REFERENCE_NUM AS pr_number "
                + "FROM PS_EINV_PO_DISTRIBUTIONS_ALL d "
                + "WHERE d.PO_HEADER_ID = po.PO_HEADER_ID "
                + "AND d.REQ_HEADER_REFERENCE_NUM IS NOT NULL)) AS pr_number";
    }

    private static String purchaseOrderBuNameSelect() {
        return "bu.BU_NAME AS bu_name";
    }

    private static String purchaseOrderMatchCount(DocumentFamily family) {
        return "SELECT COUNT(*) FROM " + family.table() + " h "
                + "LEFT JOIN legal_entity c ON c.id = h.customer_version_id "
                + "LEFT JOIN supplier sup ON sup.id = h.supplier_version_id "
                + "JOIN legal_entity le ON le.endpoint_id = NVL(h.customer_endpoint_id, c.endpoint_id) "
                + "AND le.applicable_end IS NULL "
                + "JOIN PS_EINV_PO_HEADERS_ALL po ON po.SEGMENT1 = ? AND TO_CHAR(po.SOLDTO_LE_ID) = le.erp_id "
                + "JOIN PS_EINV_POZ_SUPPLIERS_V v ON v.VENDOR_ID = po.VENDOR_ID "
                + "AND v.ATTRIBUTE7 = NVL(h.seller_endpoint_id, sup.endpoint_id) "
                + "WHERE h.id = ?";
    }

    private static String firstText(JsonNode invoice, String first, String second) {
        String value = invoice.path(first).asText("");
        if (!value.isBlank()) {
            return value;
        }
        return invoice.path(second).asText("");
    }

    private JsonNode purchaseOrder(ResultSet result, int row) throws SQLException {
        ObjectNode order = mapper.createObjectNode();
        order.put("po_number", result.getString("po_number"));
        put(order, "supplier_name", result.getString("supplier_name"));
        put(order, "supplier_site_code", result.getString("supplier_site_code"));
        put(order, "vendor_id", result.getString("vendor_id"));
        put(order, "supplier_number", result.getString("supplier_number"));
        put(order, "pr_number", result.getString("pr_number"));
        put(order, "bu_name", result.getString("bu_name"));
        return order;
    }

    private JsonNode purchaseOrderDetails(ResultSet result, int row) throws SQLException {
        ObjectNode order = (ObjectNode) purchaseOrder(result, row);
        put(order, "supplier_site_name", result.getString("supplier_site_name"));
        put(order, "document_status", result.getString("document_status"));
        put(order, "order_type", result.getString("order_type"));
        put(order, "currency_code", result.getString("currency_code"));
        put(order, "creation_date", result.getString("creation_date"));
        order.set("lines", purchaseOrderLines(result.getString("lines_json")));
        return order;
    }

    private ArrayNode purchaseOrderLines(String linesJson) {
        ArrayNode lines = mapper.createArrayNode();
        if (linesJson == null || linesJson.isBlank()) {
            return lines;
        }
        JsonNode parsed = mapper.readTree(linesJson);
        if (!parsed.isArray()) {
            return lines;
        }
        for (JsonNode line : parsed) {
            ObjectNode item = mapper.createObjectNode();
            put(item, "line_number", jsonText(line, "line_number"));
            put(item, "description", jsonText(line, "description"));
            put(item, "quantity", jsonText(line, "quantity"));
            put(item, "unit_price", jsonText(line, "unit_price"));
            lines.add(item);
        }
        return lines;
    }

    private static String jsonText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            value = node.get(field.toUpperCase());
        }
        if (value == null || value.isNull()) {
            return null;
        }
        return value.asText();
    }

    @Override
    public void assignPurchaseOrder(String legalEntityErpId, String documentNumber, String poNumber) {
        assignPurchaseOrder(DocumentFamily.PURCHASE_INVOICE, legalEntityErpId, documentNumber, poNumber);
    }

    @Override
    public void assignPurchaseOrder(DocumentFamily family, String legalEntityErpId, String documentNumber, String poNumber) {
        String documentId = purchaseDocumentId(family, legalEntityErpId, documentNumber)
                .orElseThrow(() -> new DocumentRejectedException("master_not_found document_number " + documentNumber));
        if (!matchesPurchaseOrderCandidate(family, documentId, poNumber)) {
            throw new DocumentRejectedException("purchase order was not found for this supplier and legal entity");
        }
        jdbc.update(
                "UPDATE " + family.table() + " SET order_reference_id = ? WHERE id = ?",
                poNumber,
                documentId
        );
    }

    private boolean matchesPurchaseOrderCandidate(String documentId, String poNumber) {
        return matchesPurchaseOrderCandidate(DocumentFamily.PURCHASE_INVOICE, documentId, poNumber);
    }

    private boolean matchesPurchaseOrderCandidate(DocumentFamily family, String documentId, String poNumber) {
        Integer found = jdbc.queryForObject(
                purchaseOrderMatchCount(family),
                Integer.class,
                poNumber,
                documentId
        );
        return found != null && found > 0;
    }

    public boolean purchaseInvoiceQueued(String documentId) {
        Integer queued = jdbc.queryForObject(
                "SELECT in_queue FROM purchase_invoice WHERE id = ?",
                Integer.class,
                documentId
        );
        return queued != null && queued == 1;
    }

    @Override
    public Optional<String> purchaseInvoiceId(String legalEntityErpId, String documentNumber) {
        return purchaseDocumentId(DocumentFamily.PURCHASE_INVOICE, legalEntityErpId, documentNumber);
    }

    @Override
    public Optional<String> purchaseDocumentId(DocumentFamily family, String legalEntityErpId, String documentNumber) {
        List<String> ids = jdbc.query(
                "SELECT id FROM " + family.table() + " WHERE legal_entity_erp_id = ? AND document_number = ?",
                (ResultSet result, int row) -> result.getString("id"),
                legalEntityErpId,
                documentNumber
        );
        return ids.stream().findFirst();
    }

    public Optional<JsonNode> purchaseInvoiceById(String documentId) {
        return purchaseDocumentById(DocumentFamily.PURCHASE_INVOICE, documentId);
    }

    public Optional<JsonNode> purchaseDocumentById(DocumentFamily family, String documentId) {
        List<JsonNode> rows = jdbc.query(
                purchaseDocumentSelect(family) + "WHERE h.id = ?",
                (ResultSet result, int row) -> purchaseDocument(family, result),
                documentId
        );
        return rows.stream().findFirst();
    }

    public Optional<SalesInvoiceStatus> salesInvoiceStatusById(String documentId) {
        return salesInvoiceStatus("id", documentId);
    }

    public Optional<SalesInvoiceStatus> salesInvoiceStatusByUuid(String uuid) {
        return salesInvoiceStatus("uuid", uuid);
    }

    private Optional<SalesInvoiceStatus> salesInvoiceStatus(String column, String value) {
        List<SalesInvoiceStatus> rows = jdbc.query(
                "SELECT legal_entity_erp_id, document_number, uuid, submission_status, peppol_overall_status "
                        + "FROM sales_invoice WHERE " + column + " = ?",
                (ResultSet result, int row) -> new SalesInvoiceStatus(
                        result.getString("legal_entity_erp_id"),
                        result.getString("document_number"),
                        result.getString("uuid"),
                        result.getString("submission_status"),
                        result.getString("peppol_overall_status")
                ),
                value
        );
        return rows.stream().findFirst();
    }

    @Override
    public void updatePurchaseSubmission(String documentId, String status, String error) {
        updatePurchaseSubmission(DocumentFamily.PURCHASE_INVOICE, documentId, status, error);
    }

    @Override
    public void updatePurchaseSubmission(DocumentFamily family, String documentId, String status, String error) {
        jdbc.update(
                "UPDATE " + family.table() + " SET submission_status = ? WHERE id = ?",
                status,
                documentId
        );
        replaceErrors(family, documentId, "SUBMISSION", submissionMessages(error));
    }

    @Override
    public void assignPurchaseInvoiceLegalEntity(String documentNumber, String legalEntityErpId) {
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try (CallableStatement call = connection.prepareCall("{ call assign_purchase_invoice_legal_entity(?, ?) }")) {
            call.setQueryTimeout(20);
            call.setString(1, documentNumber);
            call.setString(2, legalEntityErpId);
            call.execute();
            if (!connection.getAutoCommit()) {
                connection.commit();
            }
        } catch (Exception exception) {
            rollback(connection);
            fail(exception);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    @Override
    public void savePurchaseInvoiceReferences(String legalEntityErpId, String documentNumber, JsonNode body) {
        savePurchaseReferences(DocumentFamily.PURCHASE_INVOICE, legalEntityErpId, documentNumber, body);
    }

    @Override
    public void savePurchaseReferences(DocumentFamily family, String legalEntityErpId, String documentNumber, JsonNode body) {
        String orderReference = limited(DocumentValidator.text(body.path("order_reference"), "id"), 100, "order reference");
        String receiptReference = limited(
                DocumentValidator.text(body.path("receipt_document_reference"), "id"),
                100,
                "receipt document reference"
        );
        String accountingCost = limited(DocumentValidator.text(body, "accounting_cost"), 300, "accounting cost");
        JsonNode lines = body.path("document_lines");
        if (!lines.isArray()) {
            throw new DocumentRejectedException("missing document_lines");
        }
        List<String> accountingCosts = new ArrayList<>();
        for (JsonNode line : lines) {
            accountingCosts.add(limited(DocumentValidator.text(line, "accounting_cost"), 300, "accounting cost"));
        }
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            String documentId = purchaseDocumentId(connection, family, legalEntityErpId, documentNumber);
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE " + family.table()
                            + " SET order_reference_id = ?, receipt_document_id = ?, accounting_cost = ? WHERE id = ?"
            )) {
                setNullable(update, 1, orderReference);
                setNullable(update, 2, receiptReference);
                setNullable(update, 3, accountingCost);
                update.setString(4, documentId);
                update.executeUpdate();
            }
            List<Integer> sequences = lineSequences(connection, family, documentId);
            if (sequences.size() != accountingCosts.size()) {
                throw new DocumentRejectedException("document line count does not match");
            }
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE " + family.table() + "_line SET accounting_cost = ? WHERE document_id = ? AND line_seq = ?"
            )) {
                for (int index = 0; index < sequences.size(); index++) {
                    setNullable(update, 1, accountingCosts.get(index));
                    update.setString(2, documentId);
                    update.setInt(3, sequences.get(index));
                    update.executeUpdate();
                }
            }
            if (!connection.getAutoCommit()) {
                connection.commit();
            }
        } catch (Exception exception) {
            rollback(connection);
            fail(exception);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private String purchaseDocumentId(Connection connection, DocumentFamily family, String legalEntityErpId, String documentNumber) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement(
                "SELECT id FROM " + family.table() + " WHERE legal_entity_erp_id = ? AND document_number = ?"
        )) {
            query.setString(1, legalEntityErpId);
            query.setString(2, documentNumber);
            try (ResultSet result = query.executeQuery()) {
                if (!result.next()) {
                    throw new DocumentRejectedException("master_not_found document_number " + documentNumber);
                }
                return result.getString(1);
            }
        }
    }

    private List<Integer> lineSequences(Connection connection, DocumentFamily family, String documentId) throws SQLException {
        List<Integer> sequences = new ArrayList<>();
        try (PreparedStatement query = connection.prepareStatement(
                "SELECT line_seq FROM " + family.table() + "_line WHERE document_id = ? ORDER BY line_seq"
        )) {
            query.setString(1, documentId);
            try (ResultSet result = query.executeQuery()) {
                while (result.next()) {
                    sequences.add(result.getInt(1));
                }
            }
        }
        return sequences;
    }

    private String limited(String value, int maxLength, String field) {
        if (value != null && value.length() > maxLength) {
            throw new DocumentRejectedException(field + " is longer than " + maxLength + " characters");
        }
        return value;
    }

    private void setNullable(PreparedStatement statement, int index, String value) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.VARCHAR);
        } else {
            statement.setString(index, value);
        }
    }

    private ObjectNode purchaseDocument(DocumentFamily family, ResultSet result) throws SQLException {
        ObjectNode body = (ObjectNode) pendingDocument(family, result).body();
        body.put("id", result.getString("id"));
        body.put("document_kind", family.creditNote() ? "credit_note" : "invoice");
        body.put("legal_entity_erp_id", result.getString("legal_entity_erp_id"));
        put(body, "uuid", result.getString("uuid"));
        put(body, "supplier_erp_id", result.getString("supplier_erp_id"));
        put(body, "legal_entity_endpoint_id", result.getString("legal_entity_endpoint_id"));
        put(body, "customer_endpoint_id", result.getString("customer_endpoint_id"));
        put(body, "seller_endpoint_id", result.getString("seller_endpoint_id"));
        put(body, "seller_party_name", result.getString("seller_party_name"));
        body.put("po_matched", result.getInt("po_matched") == 1);
        String supplierVersionId = result.getString("supplier_version_id");
        if (supplierVersionId == null || supplierVersionId.isBlank()) {
            ObjectNode seller = body.putObject("accounting_supplier_party");
            put(seller, "endpoint_id", result.getString("seller_endpoint_id"));
            put(seller, "party_name", result.getString("seller_party_name"));
        } else {
            body.set("accounting_supplier_party", supplierPartyById(supplierVersionId));
        }
        String orderId = result.getString("order_reference_id");
        String salesOrderId = result.getString("sales_order_id");
        if (orderId != null || salesOrderId != null) {
            ObjectNode order = body.putObject("order_reference");
            put(order, "id", orderId);
            put(order, "sales_order_id", salesOrderId);
        }
        String receiptId = result.getString("receipt_document_id");
        if (receiptId != null) {
            body.putObject("receipt_document_reference").put("id", receiptId);
        }
        put(body, "source", result.getString("source"));
        put(body, "submission_status", result.getString("submission_status"));
        put(body, "peppol_participant_status", result.getString("peppol_participant_status"));
        put(body, "peppol_fta_status", result.getString("peppol_fta_status"));
        put(body, "peppol_overall_status", result.getString("peppol_overall_status"));
        putAmount(body, "line_extension_amount", result);
        putAmount(body, "tax_amount", result);
        putAmount(body, "payable_amount", result);
        putAmount(body, "document_sequence", result);
        putDate(body, "tax_point_date", result, "tax_point_date");
        put(body, "accounting_cost", result.getString("accounting_cost"));
        put(body, "buyer_reference", result.getString("buyer_reference"));
        put(body, "despatch_document_id", result.getString("despatch_document_id"));
        put(body, "statement_document_id", result.getString("statement_document_id"));
        put(body, "originator_document_id", result.getString("originator_document_id"));
        put(body, "contract_document_id", result.getString("contract_document_id"));
        put(body, "contract_document_desc", result.getString("contract_document_desc"));
        if (!family.creditNote()) {
            put(body, "project_reference_id", result.getString("project_reference_id"));
        }
        put(body, "pay_terms_means_id", result.getString("pay_terms_means_id"));
        put(body, "pay_terms_note", result.getString("pay_terms_note"));
        putAmount(body, "pay_terms_amount", result);
        putDate(body, "pay_terms_due_date", result, "pay_terms_due_date");
        putAmount(body, "prepaid_amount", result);
        putAmount(body, "payable_rounding_amount", result);
        put(body, "fx_source_currency", result.getString("fx_source_currency"));
        put(body, "fx_target_currency", result.getString("fx_target_currency"));
        putAmount(body, "fx_calculation_rate", result);
        putAmount(body, "allowance_total_amount", result);
        putAmount(body, "charge_total_amount", result);
        putAmount(body, "tax_exclusive_amount", result);
        putAmount(body, "tax_amount_in_aed", result);
        putAmount(body, "tax_inclusive_amount", result);
        putAmount(body, "payable_amount_in_aed", result);
        putAmount(body, "total_item_allowances", result);
        putAmount(body, "total_item_charges", result);
        putAmount(body, "total_taxable_amount", result);
        putAmount(body, "total_non_taxable_amount", result);
        String documentId = result.getString("id");
        setIfPresent(body, "tax_breakdown", taxBreakdown(family, documentId));
        setIfPresent(body, "billing_reference", billingReferences(family, documentId));
        setIfPresent(body, "allowances", adjustments(family, documentId, "allowance"));
        setIfPresent(body, "charges", adjustments(family, documentId, "charge"));
        setIfPresent(body, "attachments", attachments(family, documentId));
        return body;
    }

    private void setIfPresent(ObjectNode body, String field, ArrayNode rows) {
        if (rows != null && !rows.isEmpty()) {
            body.set(field, rows);
        }
    }

    private ArrayNode taxBreakdown(DocumentFamily family, String documentId) {
        ArrayNode rows = mapper.createArrayNode();
        jdbc.query(
                "SELECT break_seq, tax_category_code, tax_percentage, taxable_amount, tax_amount "
                        + "FROM " + family.table() + "_tax_breakdown WHERE document_id = ? ORDER BY break_seq",
                (ResultSet result) -> {
                    ObjectNode row = mapper.createObjectNode();
                    row.put("break_seq", result.getInt("break_seq"));
                    put(row, "tax_category_code", result.getString("tax_category_code"));
                    putAmount(row, "tax_percentage", result);
                    putAmount(row, "taxable_amount", result);
                    putAmount(row, "tax_amount", result);
                    rows.add(row);
                },
                documentId
        );
        return rows;
    }

    private ArrayNode billingReferences(DocumentFamily family, String documentId) {
        ArrayNode rows = mapper.createArrayNode();
        jdbc.query(
                "SELECT ref_seq, reference_id, issue_date FROM " + family.table()
                        + "_billing_ref WHERE document_id = ? ORDER BY ref_seq",
                (ResultSet result) -> {
                    ObjectNode row = mapper.createObjectNode();
                    row.put("ref_seq", result.getInt("ref_seq"));
                    put(row, "reference_id", result.getString("reference_id"));
                    putDate(row, "issue_date", result, "issue_date");
                    rows.add(row);
                },
                documentId
        );
        return rows;
    }

    private ArrayNode adjustments(DocumentFamily family, String documentId, String kind) {
        String sequence = "allowance".equals(kind) ? "allowance_seq" : "charge_seq";
        ArrayNode rows = mapper.createArrayNode();
        jdbc.query(
                "SELECT owner_type, line_seq, " + sequence + " AS item_seq, reason_code, reason, amount, "
                        + "multiplier_factor, base_amount, tax_category_id, tax_percent, tax_exemption_code, "
                        + "tax_exemption_reason, tax_scheme FROM " + family.table() + "_" + kind
                        + " WHERE document_id = ? ORDER BY owner_type, line_seq, " + sequence,
                (ResultSet result) -> {
                    ObjectNode row = mapper.createObjectNode();
                    put(row, "owner_type", result.getString("owner_type"));
                    row.put("line_seq", result.getInt("line_seq"));
                    row.put("seq", result.getInt("item_seq"));
                    put(row, "reason_code", result.getString("reason_code"));
                    put(row, "reason", result.getString("reason"));
                    putAmount(row, "amount", result);
                    putAmount(row, "multiplier_factor", result);
                    putAmount(row, "base_amount", result);
                    put(row, "tax_category_id", result.getString("tax_category_id"));
                    putAmount(row, "tax_percent", result);
                    put(row, "tax_exemption_code", result.getString("tax_exemption_code"));
                    put(row, "tax_exemption_reason", result.getString("tax_exemption_reason"));
                    put(row, "tax_scheme", result.getString("tax_scheme"));
                    rows.add(row);
                },
                documentId
        );
        return rows;
    }

    private ArrayNode attachments(DocumentFamily family, String documentId) {
        ArrayNode rows = mapper.createArrayNode();
        jdbc.query(
                "SELECT attachment_seq, attachment_id, file_name, file_type FROM " + family.table()
                        + "_attachment WHERE document_id = ? ORDER BY attachment_seq",
                (ResultSet result) -> {
                    ObjectNode row = mapper.createObjectNode();
                    row.put("attachment_seq", result.getInt("attachment_seq"));
                    put(row, "attachment_id", result.getString("attachment_id"));
                    put(row, "file_name", result.getString("file_name"));
                    put(row, "file_type", result.getString("file_type"));
                    rows.add(row);
                },
                documentId
        );
        return rows;
    }

    private void putAmount(ObjectNode body, String field, ResultSet result) throws SQLException {
        java.math.BigDecimal amount = result.getBigDecimal(field);
        if (amount != null) {
            body.put(field, amount);
        }
    }

    private void putDate(ObjectNode body, String field, ResultSet result, String column) throws SQLException {
        if (result.getDate(column) != null) {
            body.put(field, result.getDate(column).toLocalDate().toString());
        }
    }

    @Override
    public List<PendingDocument> pending() {
        List<PendingDocument> documents = new ArrayList<>();
        for (DocumentFamily family : DocumentFamily.values()) {
            documents.addAll(pending(family));
        }
        return documents;
    }

    private List<PendingDocument> pending(DocumentFamily family) {
        return documents(family, " WHERE h.submission_status = 'Pending'");
    }

    @Override
    public Optional<PendingDocument> salesInvoiceDocument(String legalEntityErpId, String documentNumber) {
        return documents(
                DocumentFamily.SALES_INVOICE,
                " WHERE h.legal_entity_erp_id = ? AND h.document_number = ?",
                legalEntityErpId,
                documentNumber
        ).stream().findFirst();
    }

    @Override
    public Optional<JsonNode> salesInvoiceDetails(String legalEntityErpId, String documentNumber) {
        Optional<PendingDocument> document = salesInvoiceDocument(legalEntityErpId, documentNumber);
        if (document.isEmpty()) {
            return Optional.empty();
        }
        ObjectNode body = (ObjectNode) document.get().body().deepCopy();
        body.remove("customer_erp_id");
        body.set("accounting_supplier_party", legalEntityParty(legalEntityErpId, body));
        jdbc.query(
                "SELECT uuid, submission_status, " + errorSummary("sales_invoice", "id")
                        + " AS submission_errors, peppol_overall_status, line_extension_amount, "
                        + "tax_exclusive_amount, tax_amount, tax_inclusive_amount, payable_amount "
                        + "FROM sales_invoice WHERE id = ?",
                (ResultSet result, int row) -> {
                    put(body, "uuid", result.getString("uuid"));
                    put(body, "submission_status", result.getString("submission_status"));
                    put(body, "submission_errors", result.getString("submission_errors"));
                    put(body, "peppol_overall_status", result.getString("peppol_overall_status"));
                    for (String field : List.of(
                            "line_extension_amount", "tax_exclusive_amount", "tax_amount",
                            "tax_inclusive_amount", "payable_amount")) {
                        java.math.BigDecimal amount = result.getBigDecimal(field);
                        if (amount != null) {
                            body.put(field, amount);
                        }
                    }
                    return null;
                },
                document.get().documentId()
        );
        return Optional.of(body);
    }

    @Override
    public List<JsonNode> listSalesInvoices(String legalEntityErpId) {
        return jdbc.query(
                "SELECT h.id, h.legal_entity_erp_id, h.document_number, h.issue_date, h.invoice_type_code, "
                        + "h.document_currency_code, h.submission_status, "
                        + errorSummary("sales_invoice", "h.id") + " AS submission_errors, h.peppol_overall_status, "
                        + "h.payable_amount, h.uuid, c.erp_id AS customer_erp_id, c.party_name AS customer_name "
                        + "FROM sales_invoice h JOIN customer c ON c.id = h.customer_version_id "
                        + "WHERE h.legal_entity_erp_id = ? ORDER BY h.issue_date DESC, h.document_number",
                (ResultSet result, int row) -> {
                    ObjectNode invoice = mapper.createObjectNode();
                    invoice.put("id", result.getString("id"));
                    invoice.put("legal_entity_erp_id", result.getString("legal_entity_erp_id"));
                    invoice.put("document_number", result.getString("document_number"));
                    Timestamp issued = result.getTimestamp("issue_date");
                    if (issued != null) {
                        invoice.put("issue_date", issued.toLocalDateTime().toLocalDate().toString());
                    }
                    put(invoice, "invoice_type_code", result.getString("invoice_type_code"));
                    put(invoice, "document_currency_code", result.getString("document_currency_code"));
                    put(invoice, "submission_status", result.getString("submission_status"));
                    put(invoice, "submission_errors", result.getString("submission_errors"));
                    put(invoice, "peppol_overall_status", result.getString("peppol_overall_status"));
                    put(invoice, "uuid", result.getString("uuid"));
                    put(invoice, "customer_erp_id", result.getString("customer_erp_id"));
                    put(invoice, "customer_name", result.getString("customer_name"));
                    java.math.BigDecimal payable = result.getBigDecimal("payable_amount");
                    if (payable != null) {
                        invoice.put("payable_amount", payable);
                    }
                    return (JsonNode) invoice;
                },
                legalEntityErpId
        );
    }

    private List<PendingDocument> documents(DocumentFamily family, String where, Object... args) {
        String typeColumn = family.creditNote() ? "h.credit_note_type_code" : "h.invoice_type_code";
        String sellerJoin = family.purchase()
                ? " JOIN supplier s ON s.id = h.supplier_version_id "
                : " JOIN legal_entity s ON s.id = h.legal_entity_version_id ";
        String extra = family.creditNote()
                ? ", h.reason_code"
                : ", h.due_date";
        String sql = "SELECT h.id, h.legal_entity_erp_id, h.document_number, h.profile_execution_id, h.issue_date, "
                + typeColumn + " AS type_code, h.document_currency_code, h.tax_currency_code, h.note, "
                + "h.buyer_customer_party_id, h.seller_supplier_party_id, "
                + "h.period_start_date, h.period_end_date, h.period_description, c.erp_id AS customer_erp_id, "
                + "h.customer_version_id"
                + (family.purchase() ? ", s.endpoint_id AS supplier_endpoint_id" : "")
                + extra
                + " FROM " + family.table() + " h"
                + (family.purchase()
                ? " JOIN legal_entity c ON c.id = h.customer_version_id"
                : " JOIN customer c ON c.id = h.customer_version_id")
                + sellerJoin
                + where;
        return jdbc.query(sql, (ResultSet result, int row) -> pendingDocument(family, result), args);
    }

    private PendingDocument pendingDocument(DocumentFamily family, ResultSet result) throws SQLException {
        String legalEntityErpId = result.getString("legal_entity_erp_id");
        Timestamp issued = result.getTimestamp("issue_date");
        LocalDateTime issue = issued.toLocalDateTime();
        ObjectNode body = mapper.createObjectNode();
        body.put("document_number", result.getString("document_number"));
        body.put("profile_execution_id", result.getString("profile_execution_id"));
        body.put("issue_date", issue.toLocalDate().toString());
        body.put("issue_time", issue.toLocalTime().withNano(0).format(DateTimeFormatter.ofPattern("HH:mm:ss")));
        body.put("document_currency_code", result.getString("document_currency_code"));
        put(body, "tax_currency_code", result.getString("tax_currency_code"));
        partyId(body, "buyer_customer_party", result.getString("buyer_customer_party_id"));
        partyId(body, "seller_supplier_party", result.getString("seller_supplier_party_id"));
        body.put("customer_erp_id", result.getString("customer_erp_id"));
        body.set(
                "accounting_customer_party",
                family.purchase()
                        ? legalEntityPartyById(result.getString("customer_version_id"))
                        : customerPartyById(result.getString("customer_version_id"))
        );
        put(body, "note", result.getString("note"));
        body.put(family.typeField(), result.getString("type_code"));
        if (family.creditNote()) {
            body.put("discrepancy_response", result.getString("reason_code"));
        } else if (result.getDate("due_date") != null) {
            body.put("due_date", result.getDate("due_date").toLocalDate().toString());
        }
        if (result.getDate("period_start_date") != null || result.getString("period_description") != null) {
            ObjectNode period = body.putObject("invoice_period");
            if (result.getDate("period_start_date") != null) {
                period.put("start_date", result.getDate("period_start_date").toLocalDate().toString());
            }
            if (result.getDate("period_end_date") != null) {
                period.put("end_date", result.getDate("period_end_date").toLocalDate().toString());
            }
            put(period, "description", result.getString("period_description"));
        }
        if (family.purchase()) {
            body.putObject("accounting_supplier_party").put("endpoint_id", result.getString("supplier_endpoint_id"));
        }
        JsonNode delivery = delivery(family, result.getString("id"));
        if (delivery != null) {
            body.set("delivery", delivery);
        }
        body.set("document_lines", lines(family, result.getString("id")));
        body.set("payment_means", paymentMeans(family, result.getString("id")));
        return new PendingDocument(
                family,
                result.getString("id"),
                legalEntityErpId,
                result.getString("document_number"),
                legalEntityProfileOrNull(legalEntityErpId, issue),
                body
        );
    }

    @FunctionalInterface
    private interface SqlRow {
        ObjectNode read(ResultSet result) throws SQLException;
    }

    private Map<Integer, ArrayNode> lineChildren(
            DocumentFamily family,
            String documentId,
            String unused,
            String sql,
            SqlRow reader
    ) {
        Map<Integer, ArrayNode> grouped = new HashMap<>();
        jdbc.query(sql, (ResultSet result) -> {
            int sequence = result.getInt("line_seq");
            grouped.computeIfAbsent(sequence, key -> mapper.createArrayNode()).add(reader.read(result));
        }, documentId);
        return grouped;
    }

    private JsonNode lines(DocumentFamily family, String documentId) {
        Map<Integer, ArrayNode> additionalIds = lineChildren(family, documentId, "_line_add_id",
                "SELECT line_seq, id_seq, item_id, scheme_id, scheme_version_id FROM " + family.table()
                        + "_line_add_id WHERE document_id = ? ORDER BY line_seq, id_seq",
                result -> {
                    ObjectNode row = mapper.createObjectNode();
                    put(row, "id", result.getString("item_id"));
                    put(row, "scheme_id", result.getString("scheme_id"));
                    put(row, "scheme_version_id", result.getString("scheme_version_id"));
                    return row;
                });
        Map<Integer, ArrayNode> attributes = lineChildren(family, documentId, "_line_attr",
                "SELECT line_seq, attr_seq, attr_name, attr_value FROM " + family.table()
                        + "_line_attr WHERE document_id = ? ORDER BY line_seq, attr_seq",
                result -> {
                    ObjectNode row = mapper.createObjectNode();
                    put(row, "name", result.getString("attr_name"));
                    put(row, "value", result.getString("attr_value"));
                    return row;
                });
        return mapper.valueToTree(jdbc.query(
                "SELECT line_seq, quantity, unit_code, item_name, description, note, accounting_cost, price_amount, price_base_quantity, "
                        + "tax_category_id, tax_percent, tax_exemption_code, tax_exemption_reason, tax_scheme, nature_code, "
                        + "commodity_code, item_classification_code, classification_list_id, classification_list_version, "
                        + "standard_item_id, standard_item_scheme_id, buyer_item_id, seller_item_id, origin_country_code, "
                        + "lot_number_id, order_line_id, order_reference_id, despatch_id, despatch_line_id, "
                        + "document_reference_id, document_type_code, period_start_date, period_end_date, period_description, "
                        + "price_allowance_reason_code, price_allowance_reason, price_allowance_amount, "
                        + "price_allowance_multiplier, price_allowance_base_amount, price_allow_tax_category_id, "
                        + "price_allow_tax_percent, price_allow_tax_exempt_code, price_allow_tax_exempt_text, price_allow_tax_scheme, "
                        + "net_amount, base_amount, total_amount, total_amount_in_aed, tax_amount, tax_amount_in_aed "
                        + "FROM " + family.table() + "_line WHERE document_id = ? ORDER BY line_seq",
                (ResultSet result, int row) -> {
                    Map<String, Object> line = new LinkedHashMap<>();
                    line.put("quantity", result.getBigDecimal("quantity"));
                    line.put("unit_code", result.getString("unit_code"));
                    line.put("name", result.getString("item_name"));
                    line.put("description", result.getString("description"));
                    putLine(line, "note", result.getString("note"));
                    if (result.getString("accounting_cost") != null) {
                        line.put("accounting_cost", result.getString("accounting_cost"));
                    }
                    putLine(line, "buyer_item_id", result.getString("buyer_item_id"));
                    putLine(line, "seller_item_id", result.getString("seller_item_id"));
                    putLine(line, "origin_country_code", result.getString("origin_country_code"));
                    putLine(line, "commodity_code", result.getString("commodity_code"));
                    putLine(line, "item_classification_code", result.getString("item_classification_code"));
                    putLine(line, "classification_list_id", result.getString("classification_list_id"));
                    putLine(line, "classification_list_version", result.getString("classification_list_version"));
                    putLine(line, "lot_number_id", result.getString("lot_number_id"));
                    putLine(line, "order_line_id", result.getString("order_line_id"));
                    putLine(line, "order_reference_id", result.getString("order_reference_id"));
                    putLine(line, "despatch_id", result.getString("despatch_id"));
                    putLine(line, "despatch_line_id", result.getString("despatch_line_id"));
                    putLine(line, "document_reference_id", result.getString("document_reference_id"));
                    putLine(line, "document_type_code", result.getString("document_type_code"));
                    putLine(line, "period_description", result.getString("period_description"));
                    if (result.getDate("period_start_date") != null) {
                        line.put("period_start_date", result.getDate("period_start_date").toLocalDate().toString());
                    }
                    if (result.getDate("period_end_date") != null) {
                        line.put("period_end_date", result.getDate("period_end_date").toLocalDate().toString());
                    }
                    putLineAmount(line, "net_amount", result.getBigDecimal("net_amount"));
                    putLineAmount(line, "base_amount", result.getBigDecimal("base_amount"));
                    putLineAmount(line, "total_amount", result.getBigDecimal("total_amount"));
                    putLineAmount(line, "total_amount_in_aed", result.getBigDecimal("total_amount_in_aed"));
                    putLineAmount(line, "tax_amount", result.getBigDecimal("tax_amount"));
                    putLineAmount(line, "tax_amount_in_aed", result.getBigDecimal("tax_amount_in_aed"));
                    Map<String, Object> price = new LinkedHashMap<>();
                    price.put("base_amount", result.getBigDecimal("price_amount"));
                    price.put("base_quantity", result.getBigDecimal("price_base_quantity"));
                    Map<String, Object> allowance = new LinkedHashMap<>();
                    putLine(allowance, "reason_code", result.getString("price_allowance_reason_code"));
                    putLine(allowance, "reason", result.getString("price_allowance_reason"));
                    putLineAmount(allowance, "amount", result.getBigDecimal("price_allowance_amount"));
                    putLineAmount(allowance, "multiplier_factor_numeric", result.getBigDecimal("price_allowance_multiplier"));
                    putLineAmount(allowance, "base_amount", result.getBigDecimal("price_allowance_base_amount"));
                    putLine(allowance, "tax_category_id", result.getString("price_allow_tax_category_id"));
                    putLineAmount(allowance, "tax_percent", result.getBigDecimal("price_allow_tax_percent"));
                    putLine(allowance, "tax_exemption_reason_code", result.getString("price_allow_tax_exempt_code"));
                    putLine(allowance, "tax_exemption_reason", result.getString("price_allow_tax_exempt_text"));
                    putLine(allowance, "tax_scheme", result.getString("price_allow_tax_scheme"));
                    if (!allowance.isEmpty()) {
                        price.put("allowance", allowance);
                    }
                    line.put("price", price);
                    int lineSeq = result.getInt("line_seq");
                    if (additionalIds.containsKey(lineSeq)) {
                        line.put("additional_item_identification", additionalIds.get(lineSeq));
                    }
                    if (attributes.containsKey(lineSeq)) {
                        line.put("additional_item_property", attributes.get(lineSeq));
                    }
                    Map<String, Object> tax = new LinkedHashMap<>();
                    tax.put("id", result.getString("tax_category_id"));
                    tax.put("percent", result.getBigDecimal("tax_percent"));
                    tax.put("tax_exemption_reason_code", result.getString("tax_exemption_code"));
                    tax.put("tax_exemption_reason", result.getString("tax_exemption_reason"));
                    tax.put("tax_scheme", result.getString("tax_scheme"));
                    line.put("classified_tax_category", tax);
                    Map<String, Object> classification = new LinkedHashMap<>();
                    putLine(classification, "nature_code", result.getString("nature_code"));
                    putLine(classification, "commodity_code", result.getString("commodity_code"));
                    putLine(classification, "item_classification_code", result.getString("item_classification_code"));
                    putLine(classification, "item_classification_list_id", result.getString("classification_list_id"));
                    putLine(classification, "item_classification_list_version_id", result.getString("classification_list_version"));
                    if (!classification.isEmpty()) {
                        line.put("commodity_classification", classification);
                    }
                    String standardItemId = result.getString("standard_item_id");
                    String standardSchemeId = result.getString("standard_item_scheme_id");
                    if (standardItemId != null || standardSchemeId != null) {
                        Map<String, Object> identification = new LinkedHashMap<>();
                        if (standardItemId != null) {
                            identification.put("id", standardItemId);
                        }
                        if (standardSchemeId != null) {
                            identification.put("scheme_id", standardSchemeId);
                        }
                        line.put("standard_item_identification", identification);
                    }
                    return line;
                },
                documentId
        ));
    }

    private JsonNode paymentMeans(DocumentFamily family, String documentId) {
        return mapper.valueToTree(jdbc.query(
                "SELECT payment_means_code, account_id, account_name, branch_id, street_name, city_name, "
                        + "country_subentity, country_code, card_primary_account_no, card_network_id, payer_financial_account_id "
                        + "FROM " + family.table() + "_pay_means WHERE document_id = ? ORDER BY means_seq",
                (ResultSet result, int row) -> {
                    Map<String, Object> means = new LinkedHashMap<>();
                    means.put("payment_means_code", result.getString("payment_means_code"));
                    if (result.getString("account_id") != null) {
                        Map<String, Object> account = new LinkedHashMap<>();
                        account.put("id", result.getString("account_id"));
                        account.put("name", result.getString("account_name"));
                        account.put("financial_institution_branch_id", result.getString("branch_id"));
                        Map<String, Object> address = new LinkedHashMap<>();
                        address.put("street_name", result.getString("street_name"));
                        address.put("city_name", result.getString("city_name"));
                        address.put("country_subentity", result.getString("country_subentity"));
                        address.put("country_code", result.getString("country_code"));
                        account.put("address", address);
                        means.put("payee_financial_account", account);
                    }
                    if (result.getString("card_primary_account_no") != null) {
                        means.put("card_account", Map.of(
                                "primary_account_number_id", result.getString("card_primary_account_no"),
                                "network_id", result.getString("card_network_id")
                        ));
                    }
                    if (result.getString("payer_financial_account_id") != null) {
                        means.put("payment_mandate", Map.of(
                                "payer_financial_account_id", result.getString("payer_financial_account_id")
                        ));
                    }
                    return means;
                },
                documentId
        ));
    }

    private JsonNode delivery(DocumentFamily family, String documentId) {
        List<ObjectNode> rows = jdbc.query(
                "SELECT actual_delivery_date, location_id, street_name, additional_street_name, city_name, postal_zone, "
                        + "country_subentity, address_line, country, country_code, party_name, party_id, terms "
                        + "FROM " + family.table() + "_delivery WHERE document_id = ?",
                (ResultSet result, int row) -> {
                    ObjectNode delivery = mapper.createObjectNode();
                    if (result.getDate("actual_delivery_date") != null) {
                        delivery.put("actual_delivery_date", result.getDate("actual_delivery_date").toLocalDate().toString());
                    }
                    ObjectNode location = mapper.createObjectNode();
                    put(location, "id", result.getString("location_id"));
                    ObjectNode address = mapper.createObjectNode();
                    put(address, "street_name", result.getString("street_name"));
                    put(address, "additional_street_name", result.getString("additional_street_name"));
                    put(address, "city_name", result.getString("city_name"));
                    put(address, "postal_zone", result.getString("postal_zone"));
                    put(address, "country_subentity", result.getString("country_subentity"));
                    put(address, "address_line", result.getString("address_line"));
                    put(address, "country", result.getString("country"));
                    put(address, "country_code", result.getString("country_code"));
                    if (!address.isEmpty()) {
                        location.set("address", address);
                    }
                    if (!location.isEmpty()) {
                        delivery.set("delivery_location", location);
                    }
                    put(delivery, "party_name", result.getString("party_name"));
                    put(delivery, "party_id", result.getString("party_id"));
                    put(delivery, "terms", result.getString("terms"));
                    return delivery.isEmpty() ? null : delivery;
                },
                documentId
        );
        for (ObjectNode row : rows) {
            if (row != null) {
                return row;
            }
        }
        return null;
    }

    private void partyId(ObjectNode body, String field, String id) {
        if (id != null && !id.isBlank()) {
            body.putObject(field).put("id", id);
        }
    }

    private void put(ObjectNode node, String field, String value) {
        if (value != null) {
            node.put(field, value);
        }
    }

    private static void putLine(Map<String, Object> line, String field, String value) {
        if (value != null && !value.isBlank()) {
            line.put(field, value);
        }
    }

    private static void putLineAmount(Map<String, Object> line, String field, java.math.BigDecimal value) {
        if (value != null) {
            line.put(field, value);
        }
    }

    @Override
    public void updateSubmission(DocumentFamily family, String documentId, String status, String errors, String marminDocumentId) {
        jdbc.update(
                "UPDATE " + family.table() + " SET submission_status = ?, uuid = NVL(?, uuid) WHERE id = ?",
                status,
                marminDocumentId,
                documentId
        );
        replaceErrors(family, documentId, "SUBMISSION", submissionMessages(errors));
    }

    private static String errorSummary(String family, String documentIdColumn) {
        return "(SELECT LISTAGG(message, '; ' ON OVERFLOW TRUNCATE '...' WITHOUT COUNT) "
                + "WITHIN GROUP (ORDER BY error_seq) FROM document_error "
                + "WHERE document_family = '" + family + "' AND document_id = " + documentIdColumn
                + " AND error_source = 'SUBMISSION')";
    }

    private void replaceErrors(DocumentFamily family, String documentId, String source, List<ErrorLine> lines) {
        jdbc.update(
                "DELETE FROM document_error WHERE document_family = ? AND document_id = ? AND error_source = ?",
                family.table(),
                documentId,
                source
        );
        int sequence = 1;
        for (ErrorLine line : lines) {
            jdbc.update(
                    "INSERT INTO document_error "
                            + "(id, document_family, document_id, error_source, error_seq, flag, reason_code, message, location, test_name) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    UUID.randomUUID().toString().replace("-", ""),
                    family.table(),
                    documentId,
                    source,
                    sequence++,
                    line.flag(),
                    line.reasonCode(),
                    truncate(line.message(), 4000),
                    truncate(line.location(), 1000),
                    truncate(line.testName(), 200)
            );
        }
    }

    private List<ErrorLine> peppolMessages(JsonNode results) {
        List<ErrorLine> lines = new ArrayList<>();
        if (results == null || results.isNull() || !results.isArray()) {
            return lines;
        }
        for (JsonNode item : results) {
            String message = DocumentValidator.text(item, "text");
            if (message == null) {
                continue;
            }
            lines.add(new ErrorLine(
                    DocumentValidator.text(item, "flag"),
                    DocumentValidator.text(item, "reasonCode"),
                    message,
                    DocumentValidator.text(item, "location"),
                    DocumentValidator.text(item, "test")
            ));
        }
        return lines;
    }

    private List<ErrorLine> submissionMessages(String errors) {
        List<ErrorLine> lines = new ArrayList<>();
        if (errors == null || errors.isBlank()) {
            return lines;
        }
        try {
            JsonNode node = mapper.readTree(errors);
            if (node.isArray()) {
                return peppolMessages(node);
            }
            JsonNode fields = node.path("errors");
            if (fields.isObject()) {
                fields.properties().forEach(field -> lines.add(new ErrorLine(
                        null,
                        field.getKey(),
                        field.getValue().asText(),
                        null,
                        null
                )));
                if (!lines.isEmpty()) {
                    return lines;
                }
            }
            if (node.isTextual() && !node.asText().isBlank()) {
                lines.add(new ErrorLine(null, null, node.asText(), null, null));
                return lines;
            }
        } catch (RuntimeException ignored) {
            // Marmin sometimes returns a plain error string.
        }
        lines.add(new ErrorLine(null, null, errors, null, null));
        return lines;
    }

    private static String truncate(String value, int limit) {
        if (value == null || value.length() <= limit) {
            return value;
        }
        return value.substring(0, limit);
    }

    private record ErrorLine(String flag, String reasonCode, String message, String location, String testName) {
    }

    private String legalEntityProfileOrNull(String legalEntityErpId, LocalDateTime issue) {
        if (legalEntityErpId == null || legalEntityErpId.isBlank() || issue == null) {
            return null;
        }
        return jdbc.query(
                "SELECT profile_id FROM legal_entity WHERE erp_id = ? "
                        + "AND applicable_start <= ? AND (applicable_end IS NULL OR ? < applicable_end)",
                result -> result.next() ? result.getString(1) : null,
                legalEntityErpId,
                Timestamp.valueOf(issue),
                Timestamp.valueOf(issue)
        );
    }

    private String legalEntityProfile(String legalEntityErpId, LocalDateTime issue) {
        return jdbc.query(
                "SELECT profile_id FROM legal_entity WHERE erp_id = ? "
                        + "AND applicable_start <= ? AND (applicable_end IS NULL OR ? < applicable_end)",
                result -> result.next() ? result.getString(1) : missing("legal_entity_erp_id", legalEntityErpId),
                legalEntityErpId,
                Timestamp.valueOf(issue),
                Timestamp.valueOf(issue)
        );
    }

    private String supplierErpIdOrNull(String legalEntityErpId, String endpointId, LocalDateTime issue) {
        if (endpointId == null) {
            return null;
        }
        return jdbc.query(
                "SELECT erp_id FROM supplier WHERE legal_entity_erp_id = ? AND endpoint_id = ? "
                        + "AND applicable_start <= ? AND (applicable_end IS NULL OR ? < applicable_end)",
                result -> result.next() ? result.getString(1) : null,
                legalEntityErpId,
                endpointId,
                Timestamp.valueOf(issue),
                Timestamp.valueOf(issue)
        );
    }

    private void requireVersion(String table, String legalEntityErpId, String erpId, LocalDateTime issue, String field) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE legal_entity_erp_id = ? AND erp_id = ? "
                        + "AND applicable_start <= ? AND (applicable_end IS NULL OR ? < applicable_end)",
                Integer.class,
                legalEntityErpId,
                erpId,
                Timestamp.valueOf(issue),
                Timestamp.valueOf(issue)
        );
        if (count == null || count == 0) {
            throw new MasterNotFoundException(field, erpId);
        }
    }

    private String callSave(DocumentFamily family, ObjectNode payload) {
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try (CallableStatement call = connection.prepareCall("{ call " + family.procedure() + "(?, ?) }")) {
            call.setQueryTimeout(20);
            call.setString(1, mapper.writeValueAsString(payload));
            call.registerOutParameter(2, Types.VARCHAR);
            call.execute();
            String documentId = call.getString(2);
            if (!connection.getAutoCommit()) {
                connection.commit();
            }
            return documentId;
        } catch (Exception exception) {
            rollback(connection);
            fail(exception);
            throw new IllegalStateException(exception);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private JsonNode rowToJson(ResultSet result, DocumentFamily family) throws SQLException {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", result.getString("id"));
        row.put("legal_entity_erp_id", result.getString("legal_entity_erp_id"));
        row.put("document_number", result.getString("document_number"));
        row.put("profile_execution_id", result.getString("profile_execution_id"));
        row.put("issue_date", result.getTimestamp("issue_date"));
        row.put(family.typeField(), result.getString("type_code"));
        row.put("document_currency_code", result.getString("document_currency_code"));
        row.put("note", result.getString("note"));
        row.put("submission_status", result.getString("submission_status"));
        row.put("submission_errors", result.getString("submission_errors"));
        row.put("uuid", result.getString("uuid"));
        return mapper.valueToTree(row);
    }

    private void copyOptional(ObjectNode payload, JsonNode body, String flatName, String partyName) {
        String id = partyId(body, flatName, partyName);
        if (id != null) {
            payload.put(flatName, id);
        }
    }

    private String partyId(JsonNode body, String flatName, String partyName) {
        String flat = DocumentValidator.text(body, flatName);
        if (flat != null) {
            return flat;
        }
        return DocumentValidator.text(body.path(partyName), "erp_id");
    }

    private LocalDateTime issueAt(JsonNode body) {
        LocalDate date = LocalDate.parse(DocumentValidator.text(body, "issue_date"));
        String time = DocumentValidator.text(body, "issue_time");
        return LocalDateTime.of(date, time == null ? LocalTime.MIDNIGHT : LocalTime.parse(time));
    }

    private String missing(String field, String id) {
        throw new MasterNotFoundException(field, id);
    }

    private void fail(Exception exception) {
        String message = exception.getMessage() == null ? "" : exception.getMessage().split("\\R", 2)[0];
        if (message.contains("ORA-20")) {
            throw new DocumentRejectedException(message);
        }
        if (exception instanceof RuntimeException runtime) {
            throw runtime;
        }
        throw new IllegalStateException(message, exception);
    }

    private void rollback(Connection connection) {
        try {
            if (!connection.getAutoCommit()) {
                connection.rollback();
            }
        } catch (SQLException ignored) {
            // The original failure is the one returned to the caller.
        }
    }
}
