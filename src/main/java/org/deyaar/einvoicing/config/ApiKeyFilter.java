package org.deyaar.einvoicing.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.deyaar.einvoicing.portal.PortalContext;
import org.deyaar.einvoicing.portal.PortalService;
import org.deyaar.einvoicing.portal.PortalUser;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Optional;
import java.util.Set;

@Component
@Order(1)
public class ApiKeyFilter extends OncePerRequestFilter {
    private static final Set<String> OPEN = Set.of("/api/auth/status", "/api/auth/login", "/api/auth/setup");
    private final DeyaarProperties properties;
    private final PortalService portal;

    public ApiKeyFilter(DeyaarProperties properties, PortalService portal) {
        this.properties = properties;
        this.portal = portal;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.equals("/health") || path.startsWith("/api/webhooks/") || !path.startsWith("/api/") || OPEN.contains(path);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String bearer = bearer(request.getHeader("Authorization"));
        if (bearer != null) {
            Optional<PortalUser> user = portal.authenticate(bearer);
            if (user.isEmpty()) {
                unauthorized(response, "sign in is required");
                return;
            }
            request.setAttribute(PortalContext.ATTRIBUTE, user.get());
            filterChain.doFilter(request, response);
            return;
        }
        String presented = request.getHeader("X-API-Key");
        if (matches(properties.getApiKey(), presented) || matches(properties.getUiApiKey(), presented)) {
            filterChain.doFilter(request, response);
            return;
        }
        unauthorized(response, "sign in is required");
    }

    private static String bearer(String authorization) {
        if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return null;
        }
        String token = authorization.substring(7).trim();
        return token.isEmpty() ? null : token;
    }

    private boolean matches(String expected, String presented) {
        return expected != null && !expected.isBlank() && expected.equals(presented);
    }

    private void unauthorized(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json");
        response.getWriter().write("{\"errors\":{\"message\":\"" + message + "\"}}");
    }
}
