package org.deyaar.einvoicing.document;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class CodeLists {
    public record Frequency(String code, String name, boolean requiresNote) {
    }

    public record Tax(String code, String rateRule, Double exactPercent, String exemptionMode,
                       boolean allowedOnDocument, boolean requiresGoods, boolean marginScheme, boolean exemptOrOutOfScope) {
    }

    private final Map<String, Frequency> frequencies = new HashMap<>();
    private final Map<String, Tax> taxes = new HashMap<>();
    private final Map<String, Set<String>> exemptions = new HashMap<>();
    private final Set<String> chargeReasons = new HashSet<>();
    private final Set<String> allowanceReasons = new HashSet<>();
    private final Set<String> goods = new HashSet<>();
    private final Map<String, String> paymentDetails = new HashMap<>();

    public void frequency(String code, String name, boolean requiresNote) {
        Frequency frequency = new Frequency(code, name, requiresNote);
        frequencies.put(code.toUpperCase(Locale.ROOT), frequency);
        frequencies.put(name.toUpperCase(Locale.ROOT), frequency);
    }

    public Frequency frequency(String codeOrName) {
        if (codeOrName == null) {
            return null;
        }
        return frequencies.get(codeOrName.toUpperCase(Locale.ROOT));
    }

    public void tax(Tax tax) {
        taxes.put(tax.code(), tax);
    }

    public Tax tax(String code) {
        return code == null ? null : taxes.get(code);
    }

    public void addExemption(String category, String code) {
        exemptions.computeIfAbsent(category, key -> new HashSet<>()).add(code);
    }

    public boolean exemption(String category, String code) {
        return code != null && exemptions.getOrDefault(category, Set.of()).contains(code);
    }

    public void addChargeReason(String code) {
        chargeReasons.add(code);
    }

    public boolean chargeReason(String code) {
        return chargeReasons.isEmpty() || chargeReasons.contains(code);
    }

    public void addAllowanceReason(String code) {
        allowanceReasons.add(code);
    }

    public boolean allowanceReason(String code) {
        return allowanceReasons.isEmpty() || allowanceReasons.contains(code);
    }

    public void addGoods(String code) {
        goods.add(code);
    }

    public boolean goods(String code) {
        return code != null && (goods.isEmpty() || goods.contains(code));
    }

    public boolean checksGoods() {
        return !goods.isEmpty();
    }

    public void payment(String code, String detail) {
        paymentDetails.put(code, detail);
    }

    public String paymentDetail(String code) {
        return paymentDetails.get(code);
    }

    public static CodeLists builtin() {
        CodeLists lists = new CodeLists();
        lists.frequency("DLY", "Daily", false);
        lists.frequency("WKY", "Weekly", false);
        lists.frequency("Q15", "Once in 15 days", false);
        lists.frequency("MTH", "Monthly", false);
        lists.frequency("Q45", "Once in 45 days", false);
        lists.frequency("Q60", "Once in 60 days", false);
        lists.frequency("QTR", "Quarterly", false);
        lists.frequency("YRL", "Yearly", false);
        lists.frequency("HYR", "Half-Yearly", false);
        lists.frequency("OTH", "Others", true);
        lists.tax(new Tax("S", "EXACT", 5.0, "NONE", true, false, false, false));
        lists.tax(new Tax("E", "ZERO", null, "REQUIRED", true, false, false, true));
        lists.tax(new Tax("O", "ZERO", null, "OPTIONAL", true, false, false, true));
        lists.tax(new Tax("Z", "ZERO", null, "OPTIONAL", true, false, false, false));
        lists.tax(new Tax("AE", "ZERO", null, "OPTIONAL", true, true, false, false));
        lists.tax(new Tax("N", "POSITIVE", null, "NONE", false, false, true, false));
        lists.addExemption("E", "DL8.46.1");
        for (String code : new String[]{"1", "10", "20", "21", "68"}) {
            lists.payment(code, "NONE");
        }
        lists.payment("30", "ACCOUNT");
        lists.payment("49", "MANDATE");
        lists.payment("54", "CARD");
        lists.payment("55", "CARD");
        return lists;
    }
}
