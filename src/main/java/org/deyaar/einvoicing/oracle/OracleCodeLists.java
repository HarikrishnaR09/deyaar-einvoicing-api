package org.deyaar.einvoicing.oracle;

import org.deyaar.einvoicing.document.CodeLists;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Component;

@Component
public class OracleCodeLists {
    private final JdbcTemplate jdbc;
    private volatile CodeLists lists;

    public OracleCodeLists(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public CodeLists get() {
        CodeLists current = lists;
        if (current == null) {
            current = load();
            lists = current;
        }
        return current;
    }

    private CodeLists load() {
        CodeLists lists = new CodeLists();
        jdbc.query("SELECT code, name, requires_note FROM billing_frequency", (RowCallbackHandler) result ->
                lists.frequency(result.getString("code"), result.getString("name"), result.getInt("requires_note") == 1));
        jdbc.query(
                "SELECT code, rate_rule, exact_percent, exemption_mode, allowed_on_document, requires_goods_or_service, margin_scheme, exempt_or_out_of_scope FROM tax_category",
                (RowCallbackHandler) result -> lists.tax(new CodeLists.Tax(
                        result.getString("code"),
                        result.getString("rate_rule"),
                        result.getObject("exact_percent") == null ? null : result.getDouble("exact_percent"),
                        result.getString("exemption_mode"),
                        result.getInt("allowed_on_document") == 1,
                        result.getInt("requires_goods_or_service") == 1,
                        result.getInt("margin_scheme") == 1,
                        result.getInt("exempt_or_out_of_scope") == 1
                ))
        );
        jdbc.query("SELECT tax_category_code, code FROM tax_exemption_reason", (RowCallbackHandler) result ->
                lists.addExemption(result.getString("tax_category_code"), result.getString("code")));
        jdbc.query("SELECT code FROM charge_reason", (RowCallbackHandler) result -> lists.addChargeReason(result.getString("code")));
        jdbc.query("SELECT code FROM allowance_reason", (RowCallbackHandler) result -> lists.addAllowanceReason(result.getString("code")));
        jdbc.query("SELECT code FROM goods_or_service", (RowCallbackHandler) result -> lists.addGoods(result.getString("code")));
        jdbc.query("SELECT code, detail FROM payment_means_code", (RowCallbackHandler) result ->
                lists.payment(result.getString("code"), result.getString("detail")));
        return lists;
    }
}
