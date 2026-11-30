package nl.jkmv.janitor;

import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(path = "/janitor/tables/{table}", produces = MediaType.APPLICATION_JSON_VALUE)
@ConditionalOnBooleanProperty("janitor.enabled")
@EnableConfigurationProperties(JanitorProperties.class)
public class JanitorController {

    private static final String SCHEMA_HEADER = "X-Schema";
    private static final String EXPECTED_ROWS_HEADER = "X-Expected-Rows";

    private final JanitorService service;

    public JanitorController(JanitorService service) {
        this.service = service;
    }

    @GetMapping
    public String search(@RequestHeader(SCHEMA_HEADER) String schema,
            @PathVariable String table,
            @RequestParam MultiValueMap<String, String> filter,
            @RequestHeader(name = EXPECTED_ROWS_HEADER, required = false) Integer expectedRows) {
        return service.search(schema, table, filter, expectedRows);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public String insert(@RequestHeader(SCHEMA_HEADER) String schema,
            @PathVariable String table,
            @RequestBody Map<String, Object> values) {
        return service.insert(schema, table, values);
    }

    @PatchMapping
    public String update(@RequestHeader(SCHEMA_HEADER) String schema,
            @PathVariable String table,
            @RequestParam MultiValueMap<String, String> filter,
            @RequestBody Map<String, Object> values,
            @RequestHeader(name = EXPECTED_ROWS_HEADER, required = false) Integer expectedRows) {
        return service.update(schema, table, filter, values, expectedRows);
    }

    @DeleteMapping
    public String delete(@RequestHeader(SCHEMA_HEADER) String schema,
            @PathVariable String table,
            @RequestParam MultiValueMap<String, String> filter,
            @RequestHeader(name = EXPECTED_ROWS_HEADER, required = false) Integer expectedRows) {
        return service.delete(schema, table, filter, expectedRows);
    }

    /** Geeft de databasefout terug, zodat een falende test te begrijpen is. */
    @ExceptionHandler(DataAccessException.class)
    ProblemDetail databaseError(DataAccessException e) {
        return ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, e.getMostSpecificCause().getMessage());
    }
}
