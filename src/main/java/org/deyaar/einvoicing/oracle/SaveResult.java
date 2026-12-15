package org.deyaar.einvoicing.oracle;

public record SaveResult(String documentId, String marminProfileId, String replacedUuid) {
    public SaveResult(String documentId, String marminProfileId) {
        this(documentId, marminProfileId, null);
    }
}
