package app.trzosik.importing;

import static org.assertj.core.api.Assertions.assertThat;

import app.trzosik.Browser;
import app.trzosik.IntegrationTest;
import app.trzosik.auth.TotpCodes;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.web.servlet.MockMvc;

/** The upload through real Tomcat multipart parsing, which MockMvc skips. */
class ImportOverHttpTest extends IntegrationTest {

    static final String BOUNDARY = "----WebKitFormBoundaryTest123";

    @Autowired
    MockMvc mvc;

    @LocalServerPort
    int port;

    String cookies;
    String xsrf;

    @BeforeEach
    void logIn() throws Exception {
        Browser b = new Browser(mvc);
        b.post("/api/setup", Map.of("householdName", "Dom Testowy", "displayName", "Jan",
                "email", "jan@example.test", "password", "Testowe-Haslo-123"));
        String secret = b.post("/api/auth/totp/setup", null).body().get("secret").asText();
        b.post("/api/auth/totp/confirm", Map.of("code", TotpCodes.at(secret, clock.instant())));
        xsrf = b.cookie("XSRF-TOKEN").getValue();
        cookies = "TRZOSIK_SESSION=" + b.cookie("TRZOSIK_SESSION").getValue() + "; XSRF-TOKEN=" + xsrf;
    }

    HttpResponse<String> post(byte[] body) throws Exception {
        return HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/imports"))
                        .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                        .header("Cookie", cookies)
                        .header("X-XSRF-TOKEN", xsrf)
                        .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    static byte[] form(String field, byte[] content) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"" + field
                + "\"; filename=\"wyciag.csv\"\r\nContent-Type: text/csv\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(content);
        out.write(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return out.toByteArray();
    }

    @Test
    void previewsAFileSentLikeSafari() throws Exception {
        HttpResponse<String> res = post(form("file", CsvStatementParserTest.fixture("two-accounts.csv")));
        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(res.body()).contains("\"rowCount\":7");
    }

    @Test
    void aFormWithoutTheFileGetsItsOwnCode() throws Exception {
        // What iOS Safari sent when the picked file was released before upload.
        HttpResponse<String> res = post(("--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8));
        assertThat(res.statusCode()).isEqualTo(400);
        assertThat(res.body()).contains("\"error\":\"NO_FILE\"");
    }
}
