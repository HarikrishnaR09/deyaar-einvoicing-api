package org.deyaar.einvoicing.web;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import org.deyaar.einvoicing.portal.PortalService;
import org.deyaar.einvoicing.portal.PortalUser;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/api")
public class AuthController {
    private final PortalService portal;
    private final ObjectMapper mapper;

    public AuthController(PortalService portal, ObjectMapper mapper) {
        this.portal = portal;
        this.mapper = mapper;
    }

    @GetMapping("/auth/status")
    public JsonNode status() {
        ObjectNode body = mapper.createObjectNode();
        body.put("setup_required", portal.setupRequired());
        return body;
    }

    @PostMapping("/auth/setup")
    public JsonNode setup(@RequestBody JsonNode body) {
        return loginBody(portal.setup(text(body, "email"), text(body, "name"), text(body, "password")));
    }

    @PostMapping("/auth/login")
    public JsonNode login(@RequestBody JsonNode body) {
        return loginBody(portal.login(text(body, "email"), text(body, "password")));
    }

    @PostMapping("/auth/logout")
    public JsonNode logout(@RequestHeader(value = "Authorization", required = false) String authorization) {
        portal.logout(bearer(authorization));
        return mapper.createObjectNode().put("signed_out", true);
    }

    @PostMapping("/auth/password")
    public JsonNode changePassword(@RequestBody JsonNode body) {
        portal.changePassword(text(body, "current_password"), text(body, "new_password"));
        return mapper.createObjectNode().put("changed", true);
    }

    @GetMapping("/users")
    public JsonNode users() {
        ArrayNode rows = mapper.createArrayNode();
        portal.listUsers().forEach(user -> rows.add(userBody(user)));
        ObjectNode body = mapper.createObjectNode();
        body.set("users", rows);
        return body;
    }

    @PostMapping("/users")
    public JsonNode createUser(@RequestBody JsonNode body) {
        PortalUser user = portal.createUser(text(body, "email"), text(body, "name"), text(body, "password"), text(body, "role"));
        return userBody(user);
    }

    @PutMapping("/users/{id}")
    public JsonNode updateUser(@PathVariable String id, @RequestBody JsonNode body) {
        List<String> endpoints = new ArrayList<>();
        JsonNode assigned = body.path("endpoint_ids");
        if (assigned.isArray()) {
            assigned.forEach(item -> endpoints.add(item.asText("")));
        }
        PortalUser user = portal.updateUser(id, text(body, "name"), text(body, "role"), text(body, "password"), endpoints);
        return userBody(user);
    }

    private JsonNode loginBody(PortalService.Login login) {
        ObjectNode body = mapper.createObjectNode();
        body.put("token", login.token());
        body.set("user", userBody(login.user()));
        return body;
    }

    private ObjectNode userBody(PortalUser user) {
        ObjectNode body = mapper.createObjectNode();
        body.put("id", user.id());
        body.put("email", user.email());
        body.put("name", user.name() == null ? "" : user.name());
        body.put("role", user.role());
        ArrayNode endpoints = body.putArray("endpoint_ids");
        user.endpoints().forEach(endpoints::add);
        return body;
    }

    private static String text(JsonNode body, String field) {
        return body.path(field).asText("");
    }

    private static String bearer(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "sign in is required");
        }
        return authorization.substring(7).trim();
    }
}
