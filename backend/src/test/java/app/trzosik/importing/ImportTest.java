package app.trzosik.importing;

import static org.assertj.core.api.Assertions.assertThat;

import app.trzosik.Browser;
import app.trzosik.Browser.Response;
import app.trzosik.IntegrationTest;
import app.trzosik.auth.TotpCodes;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MockMvc;

@ExtendWith(OutputCaptureExtension.class)
class ImportTest extends IntegrationTest {

    static final String PASSWORD = "Testowe-Haslo-123";

    @Autowired
    MockMvc mvc;

    Browser member(String household, String email) throws Exception {
        Browser b = new Browser(mvc);
        b.post("/api/setup", Map.of("householdName", household, "displayName", "Jan",
                "email", email, "password", PASSWORD));
        String secret = b.post("/api/auth/totp/setup", null).body().get("secret").asText();
        b.post("/api/auth/totp/confirm", Map.of("code", TotpCodes.at(secret, clock.instant())));
        return b;
    }

    Response upload(Browser b, String fixture) throws Exception {
        return b.upload("/api/imports", "file", fixture, CsvStatementParserTest.fixture(fixture));
    }

    Response confirm(Browser b, Response preview) throws Exception {
        return b.post("/api/imports/" + preview.body().get("token").asText() + "/confirm",
                Map.of("labels", Map.of("a1", "Konto wspólne", "a2", "Oszczędności")));
    }

    @Test
    void previewsThenStoresBothAccounts() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");

        Response preview = upload(jan, "two-accounts.csv");
        assertThat(preview.status()).isEqualTo(200);
        JsonNode p = preview.body();
        assertThat(p.get("rowCount").asInt()).isEqualTo(7);
        assertThat(p.get("repairedRows").asInt()).isEqualTo(1);
        assertThat(p.get("balanceCheck").asText()).isEqualTo("OK");
        assertThat(p.get("periodFrom").asText()).isEqualTo("2026-10-28");
        assertThat(p.get("accounts")).hasSize(2);
        assertThat(p.get("accounts").get(0).get("last4").asText()).isEqualTo("2222");
        assertThat(p.get("sample")).hasSize(ImportService.SAMPLE_ROWS);
        assertThat(count("transaction")).as("nothing stored before confirm").isZero();

        Response result = confirm(jan, preview);
        assertThat(result.status()).isEqualTo(200);
        assertThat(result.body().get("added").asInt()).isEqualTo(7);
        assertThat(count("account")).isEqualTo(2);
        assertThat(jdbc.queryForList("select label from account order by id", String.class))
                .containsExactly("Konto wspólne", "Oszczędności");
        assertThat(jdbc.queryForObject("select count(*) from transaction where amount_minor = -1250", Integer.class))
                .as("two identical coffees on one day stay two rows").isEqualTo(2);
        String batches = jan.get("/api/imports").raw().getContentAsString();
        assertThat(batches).contains("\"rowCount\":7", "\"addedCount\":7", "\"bank\":\"Millennium\"");
    }

    @Test
    void storesNoAccountNumbersOrNamesInPlainText() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        confirm(jan, upload(jan, "two-accounts.csv"));

        // Compare raw bytes: a textual dump of random ciphertext can contain "2222" by chance (e.g. octal "\\2222").
        List<byte[]> stored = new java.util.ArrayList<>();
        jdbc.query("""
                select a.number_hmac, t.counterparty_enc, t.description_enc, t.raw_key, t.counterparty_key
                  from transaction t join account a on a.id = t.account_id""", rs -> {
            for (int i = 1; i <= 5; i++) {
                if (rs.getBytes(i) != null) stored.add(rs.getBytes(i));
            }
        });
        assertThat(stored).isNotEmpty();
        for (String plain : List.of("00116000000000000000001111", "00116000000000000000002222", "KAWIARNIA",
                "SKLEP", "WYNAGRODZENIE", "NA ZYCIE")) {
            byte[] needle = plain.getBytes(StandardCharsets.UTF_8);
            assertThat(stored).noneMatch(b -> contains(b, needle));
        }
        assertThat(jdbc.queryForList("select label from account", String.class))
                .noneMatch(l -> l.matches(".*\\d{4}.*"));
    }

    static boolean contains(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= haystack.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) continue outer;
            }
            return true;
        }
        return false;
    }

    @Test
    void aTransferPointsAtOurOtherAccountWithOrWithoutThePlPrefix() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        confirm(jan, upload(jan, "two-accounts.csv"));

        // Own accounts are listed as "PL0011…", counterparties as "0011…": both must give the same HMAC,
        // so milestone 3 can spot transfers between our own accounts.
        Integer matches = jdbc.queryForObject("""
                select count(*) from transaction t join account a on a.number_hmac = t.counterparty_key
                 where a.id <> t.account_id""", Integer.class);
        assertThat(matches).isEqualTo(2);
    }

    @Test
    void aForeignCurrencyAccountKeepsItsCurrency() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        byte[] eur = new String(CsvStatementParserTest.fixture("two-accounts.csv"), StandardCharsets.UTF_8)
                .replace(",PLN", ",EUR").getBytes(StandardCharsets.UTF_8);

        Response preview = jan.upload("/api/imports", "file", "eur.csv", eur);
        assertThat(preview.body().get("accounts").get(0).get("currency").asText()).isEqualTo("EUR");
        confirm(jan, preview);
        assertThat(jdbc.queryForList("select distinct currency from account", String.class)).containsExactly("EUR");
    }

    @Test
    void theSameFileTwiceIsRefused() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        confirm(jan, upload(jan, "two-accounts.csv"));

        Response again = upload(jan, "two-accounts.csv");
        assertThat(again.status()).isEqualTo(409);
        assertThat(again.error()).isEqualTo("ALREADY_IMPORTED");
    }

    @Test
    void anOverlappingExportAddsOnlyNewRows() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        confirm(jan, upload(jan, "two-accounts.csv"));

        Response preview = upload(jan, "overlap.csv");
        JsonNode account = preview.body().get("accounts").get(0);
        assertThat(account.get("known").asBoolean()).isTrue();
        assertThat(account.get("label").asText()).isEqualTo("Oszczędności");
        assertThat(account.get("duplicates").asInt()).isEqualTo(3);

        Response result = confirm(jan, preview);
        assertThat(result.body().get("added").asInt()).isEqualTo(1);
        assertThat(result.body().get("duplicates").asInt()).isEqualTo(3);
        assertThat(count("transaction")).isEqualTo(8);
        assertThat(count("account")).isEqualTo(2);
    }

    @Test
    void aPreviewBelongsToTheHouseholdThatMadeIt() throws Exception {
        ImportPreviews previews = new ImportPreviews(clock);
        ParsedStatement statement = new CsvStatementParser().parse(CsvStatementParserTest.fixture("two-accounts.csv"));
        previews.put("t", 1, 1, "sha", statement);

        assertThat(previews.take("t", 2)).as("other household").isEmpty();
        assertThat(previews.take("t", 1)).isPresent();
        assertThat(previews.take("t", 1)).as("used once").isEmpty();
    }

    @Test
    void aPreviewExpiresAfter15Minutes() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        Response preview = upload(jan, "two-accounts.csv");

        clock.advance(Duration.ofMinutes(16));
        Response late = confirm(jan, preview);
        assertThat(late.status()).isEqualTo(410);
        assertThat(late.error()).isEqualTo("PREVIEW_EXPIRED");
    }

    @Test
    void unreadableRowsAreReportedByLineNumberOnly() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        String text = new String(CsvStatementParserTest.fixture("two-accounts.csv"), StandardCharsets.UTF_8)
                .replace("2026-10-30,2026-10-30", "wczoraj,wczoraj");

        Response r = jan.upload("/api/imports", "file", "x.csv", text.getBytes(StandardCharsets.UTF_8));
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.error()).isEqualTo("UNREADABLE_ROWS");
        assertThat(r.raw().getContentAsString()).doesNotContain("SKLEP").contains("[7]");
    }

    @Test
    void logsHoldNoAmountsOrNames(CapturedOutput output) throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        confirm(jan, upload(jan, "two-accounts.csv"));

        assertThat(output.getAll()).contains("Import batch")
                .doesNotContain("KAWIARNIA", "SKLEP", "WYNAGRODZENIE", "45.20", "5000.00",
                        "00116000000000000000001111", "00116000000000000000002222");
    }

    @Test
    void onlyFullyLoggedInMembersCanImport() throws Exception {
        Response r = new Browser(mvc).upload("/api/imports", "file", "x.csv",
                CsvStatementParserTest.fixture("two-accounts.csv"));
        assertThat(r.status()).isEqualTo(401);
    }

    int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }
}
