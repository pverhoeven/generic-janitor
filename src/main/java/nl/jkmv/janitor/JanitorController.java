package nl.jkmv.janitor;

import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(path = "/janitor/tables/{table}", produces = MediaType.APPLICATION_JSON_VALUE)
@ConditionalOnBooleanProperty("janitor.enabled")
@EnableConfigurationProperties(JanitorProperties.class)
public class JanitorController {

    private static final String SCHEMA_HEADER = "X-Schema";

    public record Insert(Map<String, Object> values) {}
    public record Update(Map<String, Object> filter, Map<String, Object> values, Integer expectedRows) {}
    public record Selection(Map<String, Object> filter, Integer expectedRows) {}

    private final JanitorService service;

    public JanitorController(JanitorService service) {
        this.service = service;
    }

    @PostMapping
    public String insert(@RequestHeader(SCHEMA_HEADER) String schema,
            @PathVariable String table, @RequestBody Insert request) {
        return service.insert(schema, table, request.values());
    }

    @PostMapping("/search")
    public String search(@RequestHeader(SCHEMA_HEADER) String schema,
            @PathVariable String table, @RequestBody Selection request) {
        return service.search(schema, table, request.filter(), request.expectedRows());
    }

    @PatchMapping
    public String update(@RequestHeader(SCHEMA_HEADER) String schema,
            @PathVariable String table, @RequestBody Update request) {
        return service.update(schema, table, request.filter(), request.values(), request.expectedRows());
    }

    @PostMapping("/delete")
    public String delete(@RequestHeader(SCHEMA_HEADER) String schema,
            @PathVariable String table, @RequestBody Selection request) {
        return service.delete(schema, table, request.filter(), request.expectedRows());
    }

    /** Geeft de databasefout terug, zodat een falende test te begrijpen is. */
    @ExceptionHandler(DataAccessException.class)
    ProblemDetail databaseError(DataAccessException e) {
        return ProblemDetail.forStatusAndDetail(
                org.springframework.http.HttpStatus.BAD_REQUEST, e.getMostSpecificCause().getMessage());
    }
}
