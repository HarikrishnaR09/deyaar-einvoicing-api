package org.deyaar.einvoicing.master;

import tools.jackson.databind.JsonNode;
import org.deyaar.einvoicing.document.DocumentValidator;
import org.deyaar.einvoicing.web.ErrorResponse;
import org.deyaar.einvoicing.web.ValidationException;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

@Component
public class MasterValidator {
    private static final Pattern DATE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");
    private static final Pattern TIMESTAMP = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}[ T]\\d{2}:\\d{2}:\\d{2}$");

    public void validate(boolean ownedByLegalEntity, JsonNode body) {
        ErrorResponse errors = new ErrorResponse();
        require(body, "erp_id", errors);
        if (ownedByLegalEntity) {
            require(body, "legal_entity_erp_id", errors);
        }
        requireEither(body, "endpoint_id", "postal_address", "endpoint_id", errors);
        requireEither(body, "endpoint_scheme_id", "postal_address", "endpoint_scheme_id", errors);
        requireEither(body, "party_name", "postal_address", "party_name", errors);
        requireEither(body, "street_name", "postal_address", "street_name", errors);
        requireEither(body, "city_name", "postal_address", "city_name", errors);
        requireEither(body, "country_subentity", "postal_address", "country_subentity", errors);
        requireEither(body, "country_code", "postal_address", "country_code", errors);
        String start = DocumentValidator.text(body, "applicable_start");
        if (start != null && !DATE.matcher(start).matches() && !TIMESTAMP.matcher(start).matches()) {
            errors.addError("applicable_start", "applicable_start must be a local date or timestamp");
        }
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }
    }

    private void require(JsonNode body, String field, ErrorResponse errors) {
        if (DocumentValidator.text(body, field) == null) {
            errors.addError(field, field + " is mandatory");
        }
    }

    private void requireEither(JsonNode body, String flat, String parent, String nested, ErrorResponse errors) {
        if (DocumentValidator.text(body, flat) == null && DocumentValidator.text(body.path(parent), nested) == null) {
            errors.addError(flat, flat + " is mandatory");
        }
    }
}
