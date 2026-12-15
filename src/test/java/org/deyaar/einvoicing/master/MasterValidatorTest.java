package org.deyaar.einvoicing.master;

import tools.jackson.databind.ObjectMapper;
import org.deyaar.einvoicing.web.ValidationException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MasterValidatorTest {
    private final MasterValidator validator = new MasterValidator();
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void legalEntityRequiresPartyFields() throws Exception {
        ValidationException exception = assertThrows(ValidationException.class, () -> validator.validate(
                false,
                mapper.readTree("{\"erp_id\":\"le-1\"}")
        ));
        assertEquals("endpoint_id is mandatory", exception.getErrorResponse().getErrors().get("endpoint_id"));
        assertEquals("party_name is mandatory", exception.getErrorResponse().getErrors().get("party_name"));
        assertEquals("country_code is mandatory", exception.getErrorResponse().getErrors().get("country_code"));
    }

    @Test
    void customerAcceptsAddressUnderPostalAddress() throws Exception {
        validator.validate(true, mapper.readTree("""
                {
                  "erp_id": "cust-1",
                  "legal_entity_erp_id": "le-1",
                  "endpoint_id": "0151:123",
                  "endpoint_scheme_id": "0235",
                  "party_name": "Buyer",
                  "postal_address": {
                    "street_name": "Al Taawun Street",
                    "city_name": "Sharjah",
                    "country_subentity": "SHJ",
                    "country_code": "AE"
                  }
                }
                """));
    }

    @Test
    void applicableStartMustBeALocalDate() throws Exception {
        ValidationException exception = assertThrows(ValidationException.class, () -> validator.validate(
                false,
                mapper.readTree("""
                        {
                          "erp_id": "le-1",
                          "endpoint_id": "0151:1",
                          "endpoint_scheme_id": "0235",
                          "party_name": "Seller",
                          "street_name": "Street",
                          "city_name": "Dubai",
                          "country_subentity": "DXB",
                          "country_code": "AE",
                          "applicable_start": "03/11/2026"
                        }
                        """)
        ));
        assertEquals(
                "applicable_start must be a local date or timestamp",
                exception.getErrorResponse().getErrors().get("applicable_start")
        );
    }
}
