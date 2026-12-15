package org.deyaar.einvoicing.oracle;

import tools.jackson.databind.JsonNode;
import org.deyaar.einvoicing.document.DocumentFamily;

public record PendingDocument(
        DocumentFamily family,
        String documentId,
        String legalEntityErpId,
        String documentNumber,
        String marminProfileId,
        JsonNode body
) {
}
