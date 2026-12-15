package org.deyaar.einvoicing.web;

import java.util.LinkedHashMap;
import java.util.Map;

public class ErrorResponse {
    private final Map<String, String> errors = new LinkedHashMap<>();

    public ErrorResponse addError(String field, String message) {
        errors.putIfAbsent(field, message);
        return this;
    }

    public Map<String, String> getErrors() {
        return errors;
    }

    public boolean isEmpty() {
        return errors.isEmpty();
    }
}
