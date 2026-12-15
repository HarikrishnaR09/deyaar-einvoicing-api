package org.deyaar.einvoicing.portal;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import jakarta.annotation.PostConstruct;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PortalStore {
    private final JdbcTemplate jdbc;

    public PortalStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PostConstruct
    public void ensureTables() {
        createIgnoringExisting("""
                CREATE TABLE portal_user (
                    id VARCHAR2(32) NOT NULL,
                    email VARCHAR2(200) NOT NULL,
                    password_hash VARCHAR2(300) NOT NULL,
                    display_name VARCHAR2(200),
                    role VARCHAR2(20) NOT NULL,
                    created_at TIMESTAMP DEFAULT SYSTIMESTAMP NOT NULL,
                    CONSTRAINT pk_portal_user PRIMARY KEY (id),
                    CONSTRAINT uk_portal_user_email UNIQUE (email),
                    CONSTRAINT ck_portal_user_role CHECK (role IN ('ADMIN', 'USER'))
                )
                """);
        createIgnoringExisting("""
                CREATE TABLE portal_session (
                    token_hash VARCHAR2(64) NOT NULL,
                    user_id VARCHAR2(32) NOT NULL,
                    expires_at TIMESTAMP NOT NULL,
                    CONSTRAINT pk_portal_session PRIMARY KEY (token_hash),
                    CONSTRAINT fk_portal_session_user FOREIGN KEY (user_id) REFERENCES portal_user (id)
                )
                """);
        createIgnoringExisting("""
                CREATE TABLE portal_user_profile (
                    user_id VARCHAR2(32) NOT NULL,
                    endpoint_id VARCHAR2(100) NOT NULL,
                    CONSTRAINT pk_portal_user_profile PRIMARY KEY (user_id, endpoint_id),
                    CONSTRAINT fk_portal_user_profile_user FOREIGN KEY (user_id) REFERENCES portal_user (id)
                )
                """);
    }

    public boolean anyUser() {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM portal_user", Integer.class);
        return count != null && count > 0;
    }

    public int adminCount() {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM portal_user WHERE role = 'ADMIN'", Integer.class);
        return count == null ? 0 : count;
    }

    public String insertUser(String email, String passwordHash, String name, String role) {
        String id = UUID.randomUUID().toString().replace("-", "");
        jdbc.update(
                "INSERT INTO portal_user (id, email, password_hash, display_name, role) VALUES (?, ?, ?, ?, ?)",
                id,
                email,
                passwordHash,
                name,
                role
        );
        return id;
    }

    public Optional<StoredCredential> credential(String email) {
        List<StoredCredential> rows = jdbc.query(
                "SELECT id, password_hash FROM portal_user WHERE email = ?",
                (result, row) -> new StoredCredential(result.getString("id"), result.getString("password_hash")),
                email
        );
        return rows.stream().findFirst();
    }

    public Optional<StoredCredential> credentialById(String id) {
        List<StoredCredential> rows = jdbc.query(
                "SELECT id, password_hash FROM portal_user WHERE id = ?",
                (result, row) -> new StoredCredential(result.getString("id"), result.getString("password_hash")),
                id
        );
        return rows.stream().findFirst();
    }

    public void updatePassword(String id, String passwordHash) {
        jdbc.update("UPDATE portal_user SET password_hash = ? WHERE id = ?", passwordHash, id);
    }

    public void updateUser(String id, String name, String role, String passwordHash) {
        if (passwordHash == null) {
            jdbc.update("UPDATE portal_user SET display_name = ?, role = ? WHERE id = ?", name, role, id);
        } else {
            jdbc.update(
                    "UPDATE portal_user SET display_name = ?, role = ?, password_hash = ? WHERE id = ?",
                    name,
                    role,
                    passwordHash,
                    id
            );
        }
    }

    public void replaceProfiles(String userId, List<String> endpointIds) {
        jdbc.update("DELETE FROM portal_user_profile WHERE user_id = ?", userId);
        for (String endpointId : endpointIds) {
            jdbc.update(
                    "INSERT INTO portal_user_profile (user_id, endpoint_id) VALUES (?, ?)",
                    userId,
                    endpointId
            );
        }
    }

    public String openSession(String userId) {
        String token = Passwords.token();
        jdbc.update(
                "INSERT INTO portal_session (token_hash, user_id, expires_at) VALUES (?, ?, ?)",
                Passwords.sha256(token),
                userId,
                Timestamp.from(Instant.now().plus(12, ChronoUnit.HOURS))
        );
        return token;
    }

    public void closeSession(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        jdbc.update("DELETE FROM portal_session WHERE token_hash = ?", Passwords.sha256(token));
    }

    public Optional<PortalUser> userForToken(String token) {
        List<String> ids = jdbc.query(
                "SELECT user_id FROM portal_session WHERE token_hash = ? AND expires_at > SYSTIMESTAMP",
                (result, row) -> result.getString("user_id"),
                Passwords.sha256(token)
        );
        if (ids.isEmpty()) {
            return Optional.empty();
        }
        return findUser(ids.get(0));
    }

    public Optional<PortalUser> findUser(String id) {
        List<PortalUser> users = users("WHERE u.id = ?", id);
        return users.stream().findFirst();
    }

    public List<PortalUser> listUsers() {
        return users("", new Object[0]);
    }

    public boolean emailTaken(String email) {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM portal_user WHERE email = ?", Integer.class, email);
        return count != null && count > 0;
    }

    public List<String> endpointsForErp(String erpId) {
        return jdbc.query(
                "SELECT endpoint_id FROM legal_entity WHERE erp_id = ? AND applicable_end IS NULL",
                (result, row) -> result.getString("endpoint_id"),
                erpId
        );
    }

    private List<PortalUser> users(String where, Object... args) {
        Map<String, MutableUser> grouped = new LinkedHashMap<>();
        jdbc.query(
                "SELECT u.id, u.email, u.display_name, u.role, p.endpoint_id "
                        + "FROM portal_user u "
                        + "LEFT JOIN portal_user_profile p ON p.user_id = u.id "
                        + where
                        + " ORDER BY u.email, p.endpoint_id",
                (ResultSet result) -> {
                    while (result.next()) {
                        String id = result.getString("id");
                        MutableUser user = grouped.computeIfAbsent(id, ignored -> mutable(result));
                        String endpointId = result.getString("endpoint_id");
                        if (endpointId != null && !endpointId.isBlank()) {
                            user.endpoints.add(endpointId);
                        }
                    }
                    return null;
                },
                args
        );
        List<PortalUser> users = new ArrayList<>();
        grouped.values().forEach(user -> users.add(user.toUser()));
        return users;
    }

    private MutableUser mutable(ResultSet result) {
        try {
            return new MutableUser(
                    result.getString("id"),
                    result.getString("email"),
                    result.getString("display_name"),
                    result.getString("role")
            );
        } catch (SQLException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private void createIgnoringExisting(String statement) {
        try {
            jdbc.execute(statement);
        } catch (DataAccessException ex) {
            if (ex.getCause() instanceof SQLException sql && sql.getErrorCode() == 955) {
                return;
            }
            throw ex;
        }
    }

    public static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    public record StoredCredential(String id, String passwordHash) {
    }

    private record MutableUser(String id, String email, String name, String role, List<String> endpoints) {
        private MutableUser(String id, String email, String name, String role) {
            this(id, email, name, role, new ArrayList<>());
        }

        private PortalUser toUser() {
            return new PortalUser(id, email, name, role, List.copyOf(endpoints));
        }
    }
}
