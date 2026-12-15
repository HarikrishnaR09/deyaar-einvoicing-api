package org.deyaar.einvoicing.web;

public class ValidationException extends RuntimeException {
    private final ErrorResponse errorResponse;

    public ValidationException(ErrorResponse errorResponse) {
        super("validation failed");
        this.errorResponse = errorResponse;
    }

    public ErrorResponse getErrorResponse() {
        return errorResponse;
    }
}
