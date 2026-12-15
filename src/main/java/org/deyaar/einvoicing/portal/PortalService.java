package org.deyaar.einvoicing.portal;

import org.deyaar.einvoicing.oracle.DocumentRejectedException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
public class PortalService {
    private final PortalStore store;

    public PortalService(PortalStore store) {
        this.store = store;
    }

    public boolean setupRequired() {
        return !store.anyUser();
    }

    public Login login(String email, String password) {
        String normalized = requireEmail(email);
        requirePassword(password);
        PortalStore.StoredCredential credential = store.credential(normalized)
                .orElseThrow(() -> new DocumentRejectedException("the email or password is wrong"));
        if (!Passwords.matches(password, credential.passwordHash())) {
            throw new DocumentRejectedException("the email or password is wrong");
        }
        return session(credential.id());
    }

    public Login setup(String email, String name, String password) {
        if (!setupRequired()) {
            throw new DocumentRejectedException("an administrator already exists");
        }
        String id = store.insertUser(requireEmail(email), Passwords.hash(requirePassword(password)), requireName(name), "ADMIN");
        return session(id);
    }

    public PortalUser createUser(String email, String name, String password, String role) {
        requireAdmin();
        String normalized = requireEmail(email);
        if (store.emailTaken(normalized)) {
            throw new DocumentRejectedException("a user with this email already exists");
        }
        String id = store.insertUser(normalized, Passwords.hash(requirePassword(password)), requireName(name), requireRole(role));
        return store.findUser(id).orElseThrow();
    }

    public PortalUser updateUser(String id, String name, String role, String password, List<String> endpointIds) {
        PortalUser actor = requireAdmin();
        PortalUser existing = store.findUser(id)
                .orElseThrow(() -> new DocumentRejectedException("user was not found"));
        String nextRole = requireRole(role);
        if (actor.id().equals(id) && existing.admin() && !"ADMIN".equals(nextRole) && store.adminCount() <= 1) {
            throw new DocumentRejectedException("the only administrator cannot be changed to a user");
        }
        String passwordHash = password == null || password.isBlank() ? null : Passwords.hash(requirePassword(password));
        store.updateUser(id, requireName(name), nextRole, passwordHash);
        store.replaceProfiles(id, cleanEndpoints(endpointIds));
        return store.findUser(id).orElseThrow();
    }

    public List<PortalUser> listUsers() {
        requireAdmin();
        return store.listUsers();
    }

    public Optional<PortalUser> authenticate(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        return store.userForToken(token);
    }

    public void logout(String token) {
        store.closeSession(token);
    }

    public void changePassword(String currentPassword, String newPassword) {
        PortalUser user = requireSignedIn();
        requirePassword(currentPassword);
        String next = requirePassword(newPassword);
        if (currentPassword.equals(next)) {
            throw new DocumentRejectedException("choose a different new password");
        }
        PortalStore.StoredCredential credential = store.credentialById(user.id())
                .orElseThrow(() -> new DocumentRejectedException("the current password is wrong"));
        if (!Passwords.matches(currentPassword, credential.passwordHash())) {
            throw new DocumentRejectedException("the current password is wrong");
        }
        store.updatePassword(user.id(), Passwords.hash(next));
    }

    private Login session(String userId) {
        String token = store.openSession(userId);
        PortalUser user = store.findUser(userId).orElseThrow();
        return new Login(token, user);
    }

    private PortalUser requireSignedIn() {
        PortalUser user = PortalContext.current();
        if (user == null) {
            throw new DocumentRejectedException("sign in is required");
        }
        return user;
    }

    private PortalUser requireAdmin() {
        PortalUser user = requireSignedIn();
        if (!user.admin()) {
            throw new PortalForbiddenException("only an administrator can manage users");
        }
        return user;
    }

    private List<String> cleanEndpoints(List<String> endpointIds) {
        Set<String> unique = new LinkedHashSet<>();
        if (endpointIds != null) {
            for (String endpointId : endpointIds) {
                if (endpointId != null && !endpointId.isBlank()) {
                    unique.add(endpointId.trim());
                }
            }
        }
        return new ArrayList<>(unique);
    }

    private String requireEmail(String email) {
        String normalized = PortalStore.normalizeEmail(email);
        int at = normalized.indexOf('@');
        if (at < 1 || at != normalized.lastIndexOf('@') || !normalized.substring(at + 1).contains(".")) {
            throw new DocumentRejectedException("enter a valid email address");
        }
        if (normalized.length() > 200) {
            throw new DocumentRejectedException("email is longer than 200 characters");
        }
        return normalized;
    }

    private String requireName(String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isBlank()) {
            throw new DocumentRejectedException("name is required");
        }
        if (trimmed.length() > 200) {
            throw new DocumentRejectedException("name is longer than 200 characters");
        }
        return trimmed;
    }

    private String requirePassword(String password) {
        if (password == null || password.length() < 8) {
            throw new DocumentRejectedException("password must be at least 8 characters");
        }
        if (password.length() > 200) {
            throw new DocumentRejectedException("password is longer than 200 characters");
        }
        return password;
    }

    private String requireRole(String role) {
        if (!"ADMIN".equals(role) && !"USER".equals(role)) {
            throw new DocumentRejectedException("role must be ADMIN or USER");
        }
        return role;
    }

    public record Login(String token, PortalUser user) {
    }
}
