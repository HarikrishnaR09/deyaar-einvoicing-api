package org.deyaar.einvoicing.portal;

import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

public final class PortalContext {
    public static final String ATTRIBUTE = "portalUser";

    private PortalContext() {
    }

    public static PortalUser current() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (!(attributes instanceof ServletRequestAttributes servlet)) {
            return null;
        }
        Object value = servlet.getRequest().getAttribute(ATTRIBUTE);
        return value instanceof PortalUser user ? user : null;
    }
}
