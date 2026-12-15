package org.deyaar.einvoicing.portal;

import java.util.List;

public record PortalUser(String id, String email, String name, String role, List<String> endpoints) {
    public boolean admin() {
        return "ADMIN".equals(role);
    }
}
