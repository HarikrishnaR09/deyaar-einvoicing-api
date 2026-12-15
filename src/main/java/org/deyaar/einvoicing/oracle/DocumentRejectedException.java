package org.deyaar.einvoicing.oracle;

public class DocumentRejectedException extends RuntimeException {
    public DocumentRejectedException(String message) {
        super(message);
    }
}
