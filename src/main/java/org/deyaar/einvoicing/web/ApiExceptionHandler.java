package org.deyaar.einvoicing.web;

import org.deyaar.einvoicing.oracle.DocumentRejectedException;
import org.deyaar.einvoicing.portal.PortalForbiddenException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(ValidationException.class)
    public ResponseEntity<ErrorResponse> validation(ValidationException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.APPLICATION_JSON)
                .body(exception.getErrorResponse());
    }

    @ExceptionHandler(MasterNotFoundException.class)
    public ResponseEntity<Map<String, Map<String, String>>> missingMaster(MasterNotFoundException exception) {
        return ResponseEntity.badRequest().body(Map.of("master_not_found", exception.getMasterNotFound()));
    }

    @ExceptionHandler(DocumentRejectedException.class)
    public ResponseEntity<ErrorResponse> rejected(DocumentRejectedException exception) {
        return ResponseEntity.badRequest().body(new ErrorResponse().addError("message", exception.getMessage()));
    }

    @ExceptionHandler(PortalForbiddenException.class)
    public ResponseEntity<ErrorResponse> forbidden(PortalForbiddenException exception) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ErrorResponse().addError("message", exception.getMessage()));
    }
}
