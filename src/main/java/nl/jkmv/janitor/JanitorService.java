package nl.jkmv.janitor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

/**
 * Waarden gaan als een JSON-parameter naar PostgreSQL; jsonb_populate_record zet ze om naar
 * de kolomtypes. Alleen gecontroleerde en gequote namen komen in de SQL terecht.
 */
@Service
@ConditionalOnBooleanProperty("janitor.enabled")
public class JanitorService {

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final JanitorProperties properties;

    public JanitorService(JdbcClient jdbc, ObjectMapper json, JanitorProperties properties) {
        this.jdbc = jdbc;
        this.json = json;
        this.properties = properties;
    }

    @Transactional
    public String insert(String schema, String table, Map<String, Object> values) {
        String target = target(schema, table);
        Set<String> columns = columns(schema, table);
        requireNotEmpty(values, "values");
        String names = values.keySet().stream()
                .map(c -> column(c, columns))
                .collect(Collectors.joining(", "));

        String sql = "INSERT INTO %1$s AS t (%2$s) SELECT %2$s FROM jsonb_populate_record(NULL::%1$s, ?::jsonb) RETURNING to_jsonb(t.*)::text"
                .formatted(target, names);

        return execute(sql, List.of(toJson(values)), null);
    }

    @Transactional(readOnly = true)
    public String search(String schema, String table, Map<String, Object> filter, Integer expectedRows) {
        String target = target(schema, table);
        String where = where(filter, columns(schema, table));

        // Een rij meer ophalen dan toegestaan, zodat we overschrijding zien.
        String sql = "SELECT to_jsonb(t.*)::text FROM %1$s AS t, jsonb_populate_record(NULL::%1$s, ?::jsonb) AS f WHERE %2$s LIMIT %3$d"
                .formatted(target, where, properties.maxRows() + 1);

        return execute(sql, List.of(toJson(filter)), expectedRows);
    }

    @Transactional
    public String update(String schema, String table, Map<String, Object> filter, Map<String, Object> values, Integer expectedRows) {
        String target = target(schema, table);
        Set<String> columns = columns(schema, table);
        String where = where(filter, columns);
        requireNotEmpty(values, "values");
        String set = values.keySet().stream()
                .map(c -> column(c, columns))
                .map(c -> c + " = v." + c)
                .collect(Collectors.joining(", "));

        String sql = "UPDATE %1$s AS t SET %2$s FROM jsonb_populate_record(NULL::%1$s, ?::jsonb) AS v, jsonb_populate_record(NULL::%1$s, ?::jsonb) AS f WHERE %3$s RETURNING to_jsonb(t.*)::text"
                .formatted(target, set, where);

        return execute(sql, List.of(toJson(values), toJson(filter)), expectedRows);
    }

    @Transactional
    public String delete(String schema, String table, Map<String, Object> filter, Integer expectedRows) {
        String target = target(schema, table);
        String where = where(filter, columns(schema, table));

        String sql = "DELETE FROM %1$s AS t USING jsonb_populate_record(NULL::%1$s, ?::jsonb) AS f WHERE %2$s RETURNING to_jsonb(t.*)::text"
                .formatted(target, where);

        return execute(sql, List.of(toJson(filter)), expectedRows);
    }

    /** Een exception na de uitvoering zorgt voor een rollback van de transactie. */
    private String execute(String sql, List<Object> parameters, Integer expectedRows) {
        List<String> rows = jdbc.sql(sql).params(parameters).query(String.class).list();
        if (rows.size() > properties.maxRows()) {
            throw error(HttpStatus.CONFLICT, "Meer dan " + properties.maxRows() + " rijen");
        }
        if (expectedRows != null && rows.size() != expectedRows) {
            throw error(HttpStatus.CONFLICT, "Verwacht " + expectedRows + " rijen, geraakt: " + rows.size());
        }
        return "[" + String.join(",", rows) + "]";
    }

    private String target(String schema, String table) {
        if (schema.equals("information_schema") || schema.startsWith("pg_")) {
            throw error(HttpStatus.FORBIDDEN, "Systeemschema niet toegestaan: " + schema);
        }
        return quote(schema) + "." + quote(table);
    }

    /** Geen kolommen betekent: de tabel bestaat niet of de databasegebruiker heeft geen rechten. */
    private Set<String> columns(String schema, String table) {
        Set<String> columns = jdbc.sql("SELECT column_name FROM information_schema.columns WHERE table_schema = ? AND table_name = ?")
                .params(schema, table)
                .query(String.class)
                .set();
        if (columns.isEmpty()) {
            throw error(HttpStatus.NOT_FOUND, "Tabel niet gevonden of geen rechten: " + schema + "." + table);
        }
        return columns;
    }

    /** Alleen gelijkheid, gecombineerd met AND. null wordt IS NULL. */
    private String where(Map<String, Object> filter, Set<String> columns) {
        requireNotEmpty(filter, "filter");
        List<String> conditions = new ArrayList<>();
        filter.forEach((name, value) -> {
            String c = column(name, columns);
            conditions.add(value == null ? "t." + c + " IS NULL" : "t." + c + " = f." + c);
        });
        return String.join(" AND ", conditions);
    }

    private String column(String name, Set<String> columns) {
        if (!columns.contains(name)) {
            throw error(HttpStatus.BAD_REQUEST, "Onbekende kolom: " + name);
        }
        return quote(name);
    }

    private static String quote(String identifier) {
        return "\"" + identifier.replace("\"", "\"\"") + "\"";
    }

    private String toJson(Map<String, Object> map) {
        return json.writeValueAsString(map);
    }

    private static void requireNotEmpty(Map<String, Object> map, String field) {
        if (map == null || map.isEmpty()) {
            throw error(HttpStatus.BAD_REQUEST, field + " is verplicht en mag niet leeg zijn");
        }
    }

    private static ResponseStatusException error(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }
}
