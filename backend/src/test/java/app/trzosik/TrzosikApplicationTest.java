package app.trzosik;

import static org.assertj.core.api.Assertions.assertThat;

import app.trzosik.shared.StatusController.Status;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "management.server.port=0")
@Import(TrzosikApplicationTest.Containers.class)
class TrzosikApplicationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class Containers {
        @Bean
        @ServiceConnection
        PostgreSQLContainer<?> postgres() {
            return new PostgreSQLContainer<>("postgres:16-alpine");
        }
    }

    @Autowired
    TestRestTemplate http;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void migrationsRunAgainstPostgres() {
        Integer count = jdbc.queryForObject("select count(*) from household", Integer.class);
        assertThat(count).isZero();
    }

    @Test
    void statusReportsDatabaseAndSchema() {
        Status status = http.getForObject("/api/status", Status.class);
        assertThat(status.app()).isEqualTo("trzosik");
        assertThat(status.database()).isTrue();
        assertThat(status.schemaVersion()).isGreaterThanOrEqualTo(1);
    }
}
