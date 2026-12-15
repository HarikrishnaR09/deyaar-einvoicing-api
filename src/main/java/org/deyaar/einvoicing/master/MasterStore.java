package org.deyaar.einvoicing.master;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import org.deyaar.einvoicing.oracle.DocumentRejectedException;
import org.deyaar.einvoicing.web.MasterNotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;

@Repository
public class MasterStore {
    private final DataSource dataSource;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public MasterStore(DataSource dataSource, JdbcTemplate jdbc, ObjectMapper mapper) {
        this.dataSource = dataSource;
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public List<JsonNode> listLegalEntities() {
        return jdbc.query(
                "SELECT erp_id, party_name, endpoint_id FROM legal_entity WHERE applicable_end IS NULL ORDER BY endpoint_id",
                (result, row) -> {
                    ObjectNode entity = mapper.createObjectNode();
                    entity.put("erp_id", result.getString("erp_id"));
                    entity.put("party_name", result.getString("party_name"));
                    entity.put("endpoint_id", result.getString("endpoint_id"));
                    return (JsonNode) entity;
                }
        );
    }

    public String save(String procedure, JsonNode body) {
        ObjectNode payload = (ObjectNode) body.deepCopy();
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try (CallableStatement call = connection.prepareCall("{ call " + procedure + "(?, ?) }")) {
            call.setQueryTimeout(20);
            call.setString(1, mapper.writeValueAsString(payload));
            call.registerOutParameter(2, Types.VARCHAR);
            call.execute();
            String id = call.getString(2);
            if (!connection.getAutoCommit()) {
                connection.commit();
            }
            return id;
        } catch (Exception exception) {
            rollback(connection);
            throw rejected(exception);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private RuntimeException rejected(Exception exception) {
        String message = exception.getMessage() == null ? "" : exception.getMessage().split("\\R", 2)[0];
        if (message.contains("master_not_found")) {
            String[] parts = message.substring(message.indexOf("master_not_found") + "master_not_found".length()).trim().split(" ", 2);
            throw new MasterNotFoundException(parts[0], parts.length > 1 ? parts[1] : "");
        }
        if (message.contains("ORA-20")) {
            throw new DocumentRejectedException(message);
        }
        if (exception instanceof RuntimeException runtime) {
            throw runtime;
        }
        throw new IllegalStateException(message, exception);
    }

    private void rollback(Connection connection) {
        try {
            if (!connection.getAutoCommit()) {
                connection.rollback();
            }
        } catch (SQLException ignored) {
            // The original failure is the one returned to the caller.
        }
    }
}
