package org.deyaar.einvoicing.web;

import java.util.Map;

public class MasterNotFoundException extends RuntimeException {
    private final Map<String, String> masterNotFound;

    public MasterNotFoundException(String field, String id) {
        super(field + " " + id);
        this.masterNotFound = Map.of(field, id);
    }

    public Map<String, String> getMasterNotFound() {
        return masterNotFound;
    }
}
