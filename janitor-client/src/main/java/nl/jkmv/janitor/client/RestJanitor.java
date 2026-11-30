package nl.jkmv.janitor.client;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** {@link Janitor} via de REST API. */
public class RestJanitor implements Janitor {

    private static final TypeReference<List<Map<String, Object>>> ROWS = new TypeReference<>() {};

    // Eigen mapper, zodat grote decimalen niet als double worden gelezen.
    private final JsonMapper json = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build();

    private final RestClient restClient;
    private final String baseUrl;
    private final String schema;

    /**
     * @param restClient hierop kun je onder andere authenticatie en timeouts instellen
     * @param baseUrl    adres van de janitor, bijvoorbeeld http://localhost:8080
     * @param schema     databaseschema, gaat mee in de header X-Schema
     */
    public RestJanitor(RestClient restClient, URI baseUrl, String schema) {
        this.restClient = Objects.requireNonNull(restClient, "restClient");
        this.baseUrl = baseUrl.toString().replaceAll("/+$", "");
        this.schema = Objects.requireNonNull(schema, "schema");
    }

    @Override
    public List<Map<String, Object>> find(String table, Filter filter) {
        return call(HttpMethod.GET, uri(table, Objects.requireNonNull(filter)), null, null);
    }

    @Override
    public Map<String, Object> insert(String table, Map<String, ?> values) {
        List<Map<String, Object>> rows = call(HttpMethod.POST, uri(table, null), values, null);
        if (rows.size() != 1) {
            throw new IllegalStateException("Verwacht 1 ingevoegde rij, ontvangen: " + rows.size());
        }
        return rows.getFirst();
    }

    @Override
    public List<Map<String, Object>> update(String table, Filter filter, Map<String, ?> values, int expectedRows) {
        return call(HttpMethod.PATCH, uri(table, Objects.requireNonNull(filter)), values, expectedRows);
    }

    @Override
    public List<Map<String, Object>> delete(String table, Filter filter, int expectedRows) {
        return call(HttpMethod.DELETE, uri(table, Objects.requireNonNull(filter)), null, expectedRows);
    }

    @Override
    public List<Map<String, Object>> deleteAll(String table, Filter filter) {
        return call(HttpMethod.DELETE, uri(table, Objects.requireNonNull(filter)), null, null);
    }

    private URI uri(String table, Filter filter) {
        String url = baseUrl + "/janitor/tables/" + Filter.encode(table);
        return URI.create(filter == null ? url : url + "?" + filter.toQueryString());
    }

    private List<Map<String, Object>> call(HttpMethod method, URI uri, Map<String, ?> body, Integer expectedRows) {
        var request = restClient.method(method)
                .uri(uri)
                .accept(MediaType.APPLICATION_JSON, MediaType.APPLICATION_PROBLEM_JSON)
                .header("X-Schema", schema);
        if (expectedRows != null) {
            request.header("X-Expected-Rows", expectedRows.toString());
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).body(json.writeValueAsString(body));
        }
        try {
            return json.readValue(request.retrieve().body(String.class), ROWS);
        } catch (RestClientResponseException e) {
            throw new JanitorException(e.getStatusCode().value(), e.getResponseBodyAsString(), e);
        }
    }
}
