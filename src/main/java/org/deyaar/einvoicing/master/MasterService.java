package org.deyaar.einvoicing.master;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import org.deyaar.einvoicing.document.DocumentValidator;
import org.deyaar.einvoicing.portal.PortalContext;
import org.deyaar.einvoicing.portal.PortalUser;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class MasterService {
    private final MasterValidator validator;
    private final MasterStore store;
    private final ObjectMapper mapper;

    public MasterService(MasterValidator validator, MasterStore store, ObjectMapper mapper) {
        this.validator = validator;
        this.store = store;
        this.mapper = mapper;
    }

    public List<JsonNode> listLegalEntities() {
        List<JsonNode> entities = store.listLegalEntities();
        PortalUser user = PortalContext.current();
        if (user == null || user.admin()) {
            return entities;
        }
        return entities.stream()
                .filter(entity -> user.endpoints().contains(entity.path("endpoint_id").asText("")))
                .toList();
    }

    public JsonNode saveLegalEntity(JsonNode body) {
        validator.validate(false, body);
        return saved("save_legal_entity", body, null);
    }

    public JsonNode saveSupplier(String legalEntityErpId, JsonNode body) {
        return saveOwned("save_supplier", legalEntityErpId, body);
    }

    public JsonNode saveCustomer(String legalEntityErpId, JsonNode body) {
        return saveOwned("save_customer", legalEntityErpId, body);
    }

    private JsonNode saveOwned(String procedure, String legalEntityErpId, JsonNode body) {
        ObjectNode payload = (ObjectNode) body.deepCopy();
        payload.put("legal_entity_erp_id", legalEntityErpId);
        validator.validate(true, payload);
        return saved(procedure, payload, legalEntityErpId);
    }

    private JsonNode saved(String procedure, JsonNode body, String legalEntityErpId) {
        String id = store.save(procedure, body);
        ObjectNode response = mapper.createObjectNode();
        response.put("id", id);
        response.put("erp_id", DocumentValidator.text(body, "erp_id"));
        if (legalEntityErpId != null) {
            response.put("legal_entity_erp_id", legalEntityErpId);
        }
        return response;
    }
}
