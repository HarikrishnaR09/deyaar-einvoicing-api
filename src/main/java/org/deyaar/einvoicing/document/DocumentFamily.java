package org.deyaar.einvoicing.document;

public enum DocumentFamily {
    SALES_INVOICE("sales_invoice", "save_sales_invoice", "invoice_type_code", new String[]{"380", "480"},
            "/api/sales-invoices/"),
    SALES_CREDIT_NOTE("sales_credit_note", "save_sales_credit_note", "credit_note_type_code", new String[]{"381", "81"},
            "/api/sales-credit-notes/"),
    PURCHASE_INVOICE("purchase_invoice", "save_purchase_invoice", "invoice_type_code", new String[]{"389"},
            "/api/purchase-invoices/"),
    PURCHASE_CREDIT_NOTE("purchase_credit_note", "save_purchase_credit_note", "credit_note_type_code", new String[]{"261"},
            "/api/purchase-credit-notes/");

    private final String table;
    private final String procedure;
    private final String typeField;
    private final String[] typeCodes;
    private final String marminPath;

    DocumentFamily(String table, String procedure, String typeField, String[] typeCodes, String marminPath) {
        this.table = table;
        this.procedure = procedure;
        this.typeField = typeField;
        this.typeCodes = typeCodes;
        this.marminPath = marminPath;
    }

    public String table() {
        return table;
    }

    public String procedure() {
        return procedure;
    }

    public String typeField() {
        return typeField;
    }

    public String[] typeCodes() {
        return typeCodes;
    }

    public String marminPath() {
        return marminPath;
    }

    public boolean purchase() {
        return this == PURCHASE_INVOICE || this == PURCHASE_CREDIT_NOTE;
    }

    public boolean creditNote() {
        return this == SALES_CREDIT_NOTE || this == PURCHASE_CREDIT_NOTE;
    }

    public boolean accepts(String typeCode) {
        for (String allowed : typeCodes) {
            if (allowed.equals(typeCode)) {
                return true;
            }
        }
        return false;
    }
}
