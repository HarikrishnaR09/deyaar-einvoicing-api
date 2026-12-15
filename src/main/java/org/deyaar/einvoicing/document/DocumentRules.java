package org.deyaar.einvoicing.document;

import tools.jackson.databind.JsonNode;

public interface DocumentRules {
    void validate(DocumentFamily family, String legalEntityErpId, JsonNode body);
}
