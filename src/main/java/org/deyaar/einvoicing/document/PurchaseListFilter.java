package org.deyaar.einvoicing.document;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class PurchaseListFilter {
    public static final List<String> DEFAULT_STATUSES = List.of("Pending", "Success");

    private final List<String> submissionStatuses;
    private final List<String> suppliers;
    private final String query;

    public PurchaseListFilter(List<String> submissionStatuses, List<String> suppliers) {
        this(submissionStatuses, suppliers, null);
    }

    public PurchaseListFilter(List<String> submissionStatuses, List<String> suppliers, String query) {
        this.submissionStatuses = clean(submissionStatuses);
        this.suppliers = clean(suppliers);
        this.query = cleanQuery(query);
    }

    public static PurchaseListFilter defaults() {
        return new PurchaseListFilter(DEFAULT_STATUSES, List.of(), null);
    }

    public static PurchaseListFilter of(List<String> submissionStatuses, List<String> suppliers) {
        return of(submissionStatuses, suppliers, null);
    }

    public static PurchaseListFilter of(List<String> submissionStatuses, List<String> suppliers, String query) {
        List<String> statuses = clean(submissionStatuses);
        if (statuses.isEmpty()) {
            statuses = new ArrayList<>(DEFAULT_STATUSES);
        }
        return new PurchaseListFilter(statuses, suppliers, query);
    }

    public List<String> submissionStatuses() {
        return submissionStatuses;
    }

    public List<String> suppliers() {
        return suppliers;
    }

    public String query() {
        return query;
    }

    private static String cleanQuery(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static List<String> clean(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String value : values) {
            if (value != null) {
                String trimmed = value.trim();
                if (!trimmed.isEmpty()) {
                    unique.add(trimmed);
                }
            }
        }
        return List.copyOf(unique);
    }
}
