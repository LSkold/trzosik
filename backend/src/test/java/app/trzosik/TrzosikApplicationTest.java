package app.trzosik;

import static org.assertj.core.api.Assertions.assertThat;

import app.trzosik.shared.StatusController.Status;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalManagementPort;

class TrzosikApplicationTest extends IntegrationTest {

    @Autowired
    TestRestTemplate http;

    @LocalManagementPort
    int managementPort;

    @Test
    void readinessProbeStaysOpenForTheDockerHealthcheck() {
        var res = http.getForEntity("http://localhost:" + managementPort + "/actuator/health/readiness", String.class);
        assertThat(res.getStatusCode().value()).isEqualTo(200);
    }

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
        assertThat(status.schemaVersion()).isGreaterThanOrEqualTo(3);
    }
}
