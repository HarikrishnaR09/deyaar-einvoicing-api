package org.deyaar.einvoicing.portal;

import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class PortalAccess {
    private final PortalStore store;

    public PortalAccess(PortalStore store) {
        this.store = store;
    }

    public void requireErp(String erpId) {
        PortalUser user = PortalContext.current();
        if (user == null || user.admin()) {
            return;
        }
        List<String> endpoints = store.endpointsForErp(erpId);
        for (String endpointId : endpoints) {
            if (user.endpoints().contains(endpointId)) {
                return;
            }
        }
        throw new PortalForbiddenException("this profile is not assigned to you");
    }

    public void requireEndpoint(String endpointId) {
        PortalUser user = PortalContext.current();
        if (user == null || user.admin()) {
            return;
        }
        if (endpointId != null && user.endpoints().contains(endpointId)) {
            return;
        }
        throw new PortalForbiddenException("this profile is not assigned to you");
    }
}
