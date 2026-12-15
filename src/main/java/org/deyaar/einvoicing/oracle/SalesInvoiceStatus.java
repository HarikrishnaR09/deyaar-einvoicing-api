package org.deyaar.einvoicing.oracle;

public record SalesInvoiceStatus(
        String legalEntityErpId,
        String documentNumber,
        String uuid,
        String submissionStatus,
        String peppolOverallStatus
) {
    public boolean sameOutcome(SalesInvoiceStatus other) {
        if (other == null) {
            return false;
        }
        return equalsText(submissionStatus, other.submissionStatus)
                && equalsText(peppolOverallStatus, other.peppolOverallStatus);
    }

    private static boolean equalsText(String left, String right) {
        String a = left == null ? "" : left;
        String b = right == null ? "" : right;
        return a.equals(b);
    }
}
