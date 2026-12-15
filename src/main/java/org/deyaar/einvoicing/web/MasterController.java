package org.deyaar.einvoicing.web;

import tools.jackson.databind.JsonNode;
import org.deyaar.einvoicing.master.MasterService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/masters")
public class MasterController {
    private final MasterService masters;

    public MasterController(MasterService masters) {
        this.masters = masters;
    }

    @GetMapping("/legal-entities")
    public List<JsonNode> listLegalEntities() {
        return masters.listLegalEntities();
    }
}
