package app.trzosik.shared;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tiny unauthenticated status endpoint for the skeleton. It shows that the
 * PWA reaches the backend and the backend reaches Postgres. It returns no
 * household data.
 */
@RestController
public class StatusController {

    public record Status(String app, String version, boolean database, int schemaVersion) {}

    private final JdbcTemplate jdbc;
    private final String version;

    public StatusController(JdbcTemplate jdbc, @Value("${trzosik.version:dev}") String version) {
        this.jdbc = jdbc;
        this.version = version;
    }

    @GetMapping("/api/status")
    public Status status() {
        Integer schema = jdbc.queryForObject(
                "select coalesce(max(installed_rank), 0) from flyway_schema_history where success",
                Integer.class);
        return new Status("trzosik", version, true, schema == null ? 0 : schema);
    }
}
