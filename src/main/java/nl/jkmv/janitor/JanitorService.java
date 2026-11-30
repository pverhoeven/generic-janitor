package nl.jkmv.janitor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.MultiValueMap;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

/**
 * Waarden gaan als een JSON-parameter naar PostgreSQL; jsonb_populate_record zet ze om naar
 * de kolomtypes. Alleen gecontroleerde en gequote namen komen in de SQL terecht.
 */
@Service
@ConditionalOnBooleanProperty("janitor.enabled")
public class JanitorService {

    /** Gereserveerde queryparameter: ?_isNull=kolom wordt "kolom IS NULL". */
    private static final String IS_NULL = "_isNull";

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
        Map<String, String> columns = columns(schema, table);
        requireNotEmpty(values, "values");
        String names = values.keySet().stream()
                .map(c -> column(c, columns))
                .collect(Collectors.joining(", "));

        String sql = "INSERT INTO %1$s AS t (%2$s) SELECT %2$s FROM jsonb_populate_record(NULL::%1$s, ?::jsonb) RETURNING to_jsonb(t.*)::text"
                .formatted(target, names);

        return execute(sql, List.of(toJson(values)), null);
    }

    @Transactional(readOnly = true)
    public String search(String schema, String table, MultiValueMap<String, String> filter, Integer expectedRows) {
        String target = target(schema, table);
        Filter where = filter(filter, columns(schema, table));

        // Een rij meer ophalen dan toegestaan, zodat we overschrijding zien.
        String sql = "SELECT to_jsonb(t.*)::text FROM %1$s AS t, jsonb_populate_record(NULL::%1$s, ?::jsonb) AS f WHERE %2$s LIMIT %3$d"
                .formatted(target, where.sql(), properties.maxRows() + 1);

        return execute(sql, List.of(toJson(where.values())), expectedRows);
    }

    @Transactional
    public String update(String schema, String table, MultiValueMap<String, String> filter, Map<String, Object> values, Integer expectedRows) {
        String target = target(schema, table);
        Map<String, String> columns = columns(schema, table);
        Filter where = filter(filter, columns);
        requireNotEmpty(values, "values");
        String set = values.keySet().stream()
                .map(c -> column(c, columns))
                .map(c -> c + " = v." + c)
                .collect(Collectors.joining(", "));

        String sql = "UPDATE %1$s AS t SET %2$s FROM jsonb_populate_record(NULL::%1$s, ?::jsonb) AS v, jsonb_populate_record(NULL::%1$s, ?::jsonb) AS f WHERE %3$s RETURNING to_jsonb(t.*)::text"
                .formatted(target, set, where.sql());

        return execute(sql, List.of(toJson(values), toJson(where.values())), expectedRows);
    }

    @Transactional
    public String delete(String schema, String table, MultiValueMap<String, String> filter, Integer expectedRows) {
        String target = target(schema, table);
        Filter where = filter(filter, columns(schema, table));

        String sql = "DELETE FROM %1$s AS t USING jsonb_populate_record(NULL::%1$s, ?::jsonb) AS f WHERE %2$s RETURNING to_jsonb(t.*)::text"
                .formatted(target, where.sql());

        return execute(sql, List.of(toJson(where.values())), expectedRows);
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

    /**
     * Kolomnaam met datatype. Geen kolommen betekent: de tabel bestaat niet of de
     * databasegebruiker heeft geen rechten.
     */
    private Map<String, String> columns(String schema, String table) {
        Map<String, String> columns = jdbc.sql("SELECT column_name, data_type FROM information_schema.columns WHERE table_schema = ? AND table_name = ?")
                .params(schema, table)
                .query((rs, rowNum) -> Map.entry(rs.getString(1), rs.getString(2)))
                .list()
                .stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        if (columns.isEmpty()) {
            throw error(HttpStatus.NOT_FOUND, "Tabel niet gevonden of geen rechten: " + schema + "." + table);
        }
        return columns;
    }

    private record Filter(String sql, Map<String, Object> values) {}

    /** Alleen gelijkheid en IS NULL, gecombineerd met AND. */
    private Filter filter(MultiValueMap<String, String> parameters, Map<String, String> columns) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> values = new LinkedHashMap<>();
        parameters.forEach((name, list) -> {
            if (name.equals(IS_NULL)) {
                list.forEach(c -> conditions.add("t." + column(c, columns) + " IS NULL"));
                return;
            }
            String c = column(name, columns);
            if (list.size() != 1) {
                throw error(HttpStatus.BAD_REQUEST, "Parameter komt meer dan een keer voor: " + name);
            }
            if (columns.get(name).startsWith("json")) {
                throw error(HttpStatus.BAD_REQUEST, "Filteren op json/jsonb wordt niet ondersteund: " + name);
            }
            conditions.add("t." + c + " = f." + c);
            values.put(name, list.getFirst());
        });
        if (conditions.isEmpty()) {
            throw error(HttpStatus.BAD_REQUEST, "Minimaal een filter is verplicht");
        }
        return new Filter(String.join(" AND ", conditions), values);
    }

    private String column(String name, Map<String, String> columns) {
        if (!columns.containsKey(name)) {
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
