package org.deyaar.einvoicing.document;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Clob;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

@Repository
public class MarminWebhookEventStore {
    private static final String COLUMNS = """
            id, webhook_event_id, org_id, event_type, profile_id, resource_id, resource_url,
            TO_CHAR(event_timestamp, 'YYYY-MM-DD HH24:MI:SS') AS event_timestamp,
            process_status,
            TO_CHAR(received_at, 'YYYY-MM-DD HH24:MI:SS') AS received_at,
            TO_CHAR(processed_at, 'YYYY-MM-DD HH24:MI:SS') AS processed_at,
            process_error
            """;

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public MarminWebhookEventStore(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public ArrayNode list() {
        ArrayNode rows = mapper.createArrayNode();
        jdbc.query(
                "SELECT " + COLUMNS + " FROM marmin_webhook_event WHERE process_status = 'FAILED' ORDER BY received_at DESC FETCH FIRST 500 ROWS ONLY",
                (result, row) -> {
                    rows.add(event(result, false));
                    return null;
                }
        );
        return rows;
    }

    public Optional<ObjectNode> find(String id) {
        List<ObjectNode> rows = jdbc.query(
                "SELECT " + COLUMNS + ", payload FROM marmin_webhook_event WHERE id = ?",
                (result, row) -> event(result, true),
                id
        );
        return rows.stream().findFirst();
    }

    private ObjectNode event(ResultSet result, boolean includePayload) throws SQLException {
        ObjectNode body = mapper.createObjectNode();
        body.put("id", result.getString("id"));
        body.put("webhook_event_id", result.getString("webhook_event_id"));
        put(body, "org_id", result.getString("org_id"));
        put(body, "event_type", result.getString("event_type"));
        put(body, "profile_id", result.getString("profile_id"));
        put(body, "resource_id", result.getString("resource_id"));
        body.put("resource_url", result.getString("resource_url"));
        put(body, "event_timestamp", result.getString("event_timestamp"));
        body.put("process_status", result.getString("process_status"));
        body.put("received_at", result.getString("received_at"));
        put(body, "processed_at", result.getString("processed_at"));
        put(body, "process_error", result.getString("process_error"));
        if (includePayload) {
            put(body, "payload", payload(result));
        }
        return body;
    }

    private static String payload(ResultSet result) throws SQLException {
        Clob clob = result.getClob("payload");
        if (clob == null) {
            return null;
        }
        long length = clob.length();
        int shown = (int) Math.min(length, 200_000);
        String text = clob.getSubString(1, shown);
        if (length > shown) {
            return text + "\n… truncated";
        }
        return text;
    }

    private static void put(ObjectNode body, String field, String value) {
        if (value == null) {
            body.putNull(field);
        } else {
            body.put(field, value);
        }
    }
}
