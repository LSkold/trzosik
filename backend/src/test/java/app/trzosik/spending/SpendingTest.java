package app.trzosik.spending;

import static org.assertj.core.api.Assertions.assertThat;

import app.trzosik.Browser;
import app.trzosik.Browser.Response;
import app.trzosik.IntegrationTest;
import app.trzosik.auth.TotpCodes;
import app.trzosik.transaction.Transfers;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MockMvc;

@ExtendWith(OutputCaptureExtension.class)
class SpendingTest extends IntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    Transfers transfers;

    Browser member(String household, String email) throws Exception {
        Browser b = new Browser(mvc);
        b.post("/api/setup", Map.of("householdName", household, "displayName", "Jan",
                "email", email, "password", "Testowe-Haslo-123"));
        String secret = b.post("/api/auth/totp/setup", null).body().get("secret").asText();
        b.post("/api/auth/totp/confirm", Map.of("code", TotpCodes.at(secret, clock.instant())));
        return b;
    }

    static byte[] fixture(String name) throws IOException {
        try (InputStream in = SpendingTest.class.getResourceAsStream("/fixtures/millennium/" + name)) {
            return in.readAllBytes();
        }
    }

    void importFile(Browser b, String fixture) throws Exception {
        Response preview = b.upload("/api/imports", "file", fixture, fixture(fixture));
        assertThat(preview.status()).isEqualTo(200);
        Response done = b.post("/api/imports/" + preview.body().get("token").asText() + "/confirm",
                Map.of("labels", Map.of()));
        assertThat(done.status()).isEqualTo(200);
    }

    JsonNode summary(Browser b, String query) throws Exception {
        Response r = b.get("/api/spending/summary" + query);
        assertThat(r.status()).isEqualTo(200);
        return r.body();
    }

    static List<String> categories(JsonNode summary) {
        List<String> out = new ArrayList<>();
        summary.get("categories").forEach(c -> out.add(c.get("code").asText() + "=" + c.get("amountMinor").asLong()));
        return out;
    }

    long transactionId(long amountMinor) {
        return jdbc.queryForObject("select id from transaction where amount_minor = ?", Long.class, amountMinor);
    }

    @Test
    void summarizesAMonth() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-months.csv");

        JsonNode nov = summary(jan, "?month=2026-11");
        assertThat(nov.get("month").asText()).isEqualTo("2026-11");
        assertThat(nov.get("incomeMinor").asLong()).isEqualTo(400_000);
        assertThat(nov.get("spendingMinor").asLong()).isEqualTo(133_500);
        assertThat(nov.get("leftMinor").asLong()).isEqualTo(266_500);
        assertThat(nov.get("usedPercent").asInt()).isEqualTo(33);
        // Biggest first; "Bez kategorii" is a bar like any other.
        assertThat(categories(nov)).containsExactly("UNCATEGORIZED=103000", "GROCERIES=25000", "EATING_OUT=5500");
        assertThat(nov.get("months").toString()).isEqualTo("[\"2026-11\",\"2026-10\"]");
        assertThat(nov.get("members")).hasSize(1);
    }

    @Test
    void theFactIsTheBiggestIncreaseOverBothThresholds() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-months.csv");

        // Groceries 100 → 250 zł: +150 zł, +150%. The café went up only 5 zł, "Bez kategorii" is never a fact.
        JsonNode fact = summary(jan, "?month=2026-11").get("fact");
        assertThat(fact.get("name").asText()).isEqualTo("Spożywcze");
        assertThat(fact.get("percent").asInt()).isEqualTo(150);
        assertThat(fact.get("currentMinor").asLong()).isEqualTo(25_000);
        assertThat(fact.get("previousMinor").asLong()).isEqualTo(10_000);
        assertThat(fact.get("previousMonth").asText()).isEqualTo("2026-10");
        // October has nothing to compare with.
        assertThat(summary(jan, "?month=2026-10").get("fact").isNull()).isTrue();
    }

    @Test
    void factNeedsTenPercentAndFiftyZloty() {
        var prev = Map.of(
                1L, new SpendingSummary.Totals(1, "GROCERIES", "Spożywcze", "SPENDING", -100_000),
                3L, new SpendingSummary.Totals(3, "EATING_OUT", "Restauracje", "SPENDING", -10_000));
        // +60 zł on 1 000 zł is only 6%; +40 zł on 100 zł is under 50 zł.
        var current = List.of(new SpendingSummary.CategoryTotal(1, "GROCERIES", "Spożywcze", 106_000),
                new SpendingSummary.CategoryTotal(3, "EATING_OUT", "Restauracje", 14_000));
        assertThat(SpendingSummary.fact(current, prev, java.time.YearMonth.of(2026, 10))).isNull();
        // +100 zł on 1 000 zł: exactly 10% and over 50 zł.
        var enough = List.of(new SpendingSummary.CategoryTotal(1, "GROCERIES", "Spożywcze", 110_000));
        assertThat(SpendingSummary.fact(enough, prev, java.time.YearMonth.of(2026, 10)).percent()).isEqualTo(10);
    }

    @Test
    void defaultsToTheLatestMonthWithData() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-months.csv");

        clock.set(Instant.parse("2026-12-02T10:00:00Z"));   // December has no transactions yet
        assertThat(summary(jan, "").get("month").asText()).isEqualTo("2026-11");
        clock.set(Instant.parse("2026-11-30T23:30:00Z"));   // already 1 December in Warsaw, still no data
        assertThat(summary(jan, "").get("month").asText()).isEqualTo("2026-11");
    }

    @Test
    void transfersBetweenOwnAccountsNeverCount() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-accounts.csv");

        // 300 zł from one of our accounts to the other: both sides are internal.
        assertThat(jdbc.queryForList("""
                select internal_source from transaction where abs(amount_minor) = 30000 and is_internal""",
                String.class)).containsExactly("ACCOUNT", "ACCOUNT");
        JsonNode nov = summary(jan, "?month=2026-11");
        assertThat(nov.get("incomeMinor").asLong()).isZero();
        assertThat(nov.get("spendingMinor").asLong()).isEqualTo(9_999 + 1_250 + 1_250);
        // They are not waiting in "Przypisz" either, and are listed separately.
        assertThat(jan.get("/api/merchants/uncategorized").body().get("merchants").toString())
                .doesNotContain("Jan Testowy");
        JsonNode internal = jan.get("/api/spending/transactions?month=2026-11&internal=true").body().get("rows");
        assertThat(internal).hasSize(2);
        assertThat(internal.get(0).get("internalSource").asText()).isEqualTo("ACCOUNT");
    }

    @Test
    void anAccountAddedLaterMarksEarlierTransfersToIt() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "overlap.csv");   // only account …1111; the 300 zł goes to …2222, unknown yet
        assertThat(jdbc.queryForObject("select is_internal from transaction where amount_minor = -30000",
                Boolean.class)).isFalse();

        importFile(jan, "two-accounts.csv");   // brings account …2222
        assertThat(jdbc.queryForObject("select is_internal from transaction where amount_minor = -30000",
                Boolean.class)).isTrue();
    }

    @Test
    void markingByHandMovesATransactionOutOfSpending() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-months.csv");
        long transfer = transactionId(-100_000);   // to …4444, an account not in the app

        assertThat(jan.put("/api/transactions/" + transfer + "/internal", Map.of("internal", true)).status())
                .isEqualTo(200);
        JsonNode nov = summary(jan, "?month=2026-11");
        assertThat(nov.get("spendingMinor").asLong()).isEqualTo(33_500);
        assertThat(categories(nov)).containsExactly("GROCERIES=25000", "EATING_OUT=5500", "UNCATEGORIZED=3000");

        // And back.
        jan.put("/api/transactions/" + transfer + "/internal", Map.of("internal", false));
        assertThat(summary(jan, "?month=2026-11").get("spendingMinor").asLong()).isEqualTo(133_500);
    }

    @Test
    void aChoiceByHandIsNeverOverridden() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-accounts.csv");
        long out = transactionId(-30_000);

        jan.put("/api/transactions/" + out + "/internal", Map.of("internal", false));
        long householdId = jdbc.queryForObject("select id from household", Long.class);
        transfers.markOwnAccounts(householdId);   // as after the next import

        assertThat(jdbc.queryForObject("select is_internal from transaction where id = ?", Boolean.class, out))
                .isFalse();
    }

    @Test
    void listsTheTransactionsOfACategory() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-months.csv");

        Response r = jan.get("/api/spending/transactions?month=2026-11&category=1");   // Spożywcze
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().get("total").asInt()).isEqualTo(1);
        assertThat(r.body().get("rows")).hasSize(1);
        JsonNode row = r.body().get("rows").get(0);
        assertThat(row.get("date").asText()).isEqualTo("2026-11-05");
        assertThat(row.get("amountMinor").asLong()).isEqualTo(-25_000);
        assertThat(row.get("merchant").asText()).isEqualTo("Żabka");
        assertThat(row.get("owner").asText()).isEqualTo("Jan");
        assertThat(row.get("internal").asBoolean()).isFalse();
    }

    @Test
    void filtersByPerson() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-months.csv");
        long janId = jdbc.queryForObject("select id from app_user", Long.class);

        assertThat(summary(jan, "?month=2026-11&owner=" + janId).get("spendingMinor").asLong()).isEqualTo(133_500);
        assertThat(summary(jan, "?month=2026-11&owner=" + (janId + 100)).get("spendingMinor").asLong()).isZero();
    }

    @Test
    void anotherHouseholdSeesNothingAndCannotMarkOurs() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-months.csv");
        long transfer = transactionId(-100_000);
        // A second household (created directly: setup is only allowed once).
        Browser ewa = new Browser(mvc);
        jdbc.update("insert into household (name) values ('Dom Obcy')");
        String invite = jan.post("/api/household/invites", null).body().get("token").asText();
        long other = jdbc.queryForObject("select max(id) from household", Long.class);
        jdbc.update("update household_invite set household_id = ?", other);
        ewa.post("/api/invites/accept", Map.of("token", invite, "displayName", "Ewa",
                "email", "ewa@example.test", "password", "Testowe-Haslo-123"));
        String secret = ewa.post("/api/auth/totp/setup", null).body().get("secret").asText();
        ewa.post("/api/auth/totp/confirm", Map.of("code", TotpCodes.at(secret, clock.instant())));

        assertThat(summary(ewa, "?month=2026-11").get("spendingMinor").asLong()).isZero();
        assertThat(ewa.get("/api/spending/transactions?month=2026-11").body().get("rows")).isEmpty();
        assertThat(ewa.put("/api/transactions/" + transfer + "/internal", Map.of("internal", true)).status())
                .isEqualTo(404);
        assertThat(jdbc.queryForObject("select is_internal from transaction where id = ?", Boolean.class, transfer))
                .isFalse();
    }

    @Test
    void aTransferKeepsNoTexts() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-accounts.csv");
        assertThat(jdbc.queryForObject("""
                select count(*) from transaction where is_internal
                   and (counterparty_enc is not null or description_enc is not null)""", Integer.class)).isZero();

        importFile(jan, "two-months.csv");
        long transfer = transactionId(-100_000);
        // Marked by hand: the texts stay, so undoing a wrong tap loses nothing.
        jan.put("/api/transactions/" + transfer + "/internal", Map.of("internal", true));
        assertThat(jdbc.queryForObject("select description_enc is not null from transaction where id = ?",
                Boolean.class, transfer)).isTrue();
    }

    @Test
    void aMonthWithOnlyTransfersIsNotOffered() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-months.csv");
        jdbc.update("update transaction set booking_date = date '2026-12-01', is_internal = true where amount_minor = -100000");

        clock.set(Instant.parse("2026-12-02T10:00:00Z"));
        JsonNode s = summary(jan, "");
        assertThat(s.get("month").asText()).isEqualTo("2026-11");
        assertThat(s.get("months").toString()).isEqualTo("[\"2026-11\",\"2026-10\"]");
    }

    @Test
    void rowsWithoutACategoryYetStillCountByDirection() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-months.csv");
        jdbc.update("update transaction set category_id = null, category_source = null where booking_date >= date '2026-11-01'");

        JsonNode nov = summary(jan, "?month=2026-11");
        assertThat(nov.get("incomeMinor").asLong()).isEqualTo(400_000);
        assertThat(nov.get("spendingMinor").asLong()).isEqualTo(133_500);
        JsonNode list = jan.get("/api/spending/transactions?month=2026-11&category=14").body();
        assertThat(list.get("total").asInt()).isEqualTo(4);
    }

    @Test
    void aTransferIsNotTheBiggestPaymentForRefunds() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-accounts.csv");   // JAN TESTOWY: -300 and +300, both internal
        long merchant = jdbc.queryForObject("select merchant_id from transaction where amount_minor = -30000",
                Long.class);
        jan.put("/api/merchants/" + merchant + "/category", Map.of("categoryId", 12));
        jan.put("/api/transactions/" + transactionId(30_000) + "/internal", Map.of("internal", false));

        // +300 from the same name is money in, not a refund of the (internal) 300 out.
        assertThat(jdbc.queryForObject("select category_id from transaction where amount_minor = 30000", Long.class))
                .isEqualTo(13L);
    }

    @Test
    void markingATransferDecidesRefundsAgain() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-accounts.csv");
        long out = transactionId(-30_000);
        long in = transactionId(30_000);
        jan.put("/api/transactions/" + out + "/internal", Map.of("internal", false));
        jan.put("/api/transactions/" + in + "/internal", Map.of("internal", false));
        long merchant = jdbc.queryForObject("select merchant_id from transaction where id = ?", Long.class, out);
        jan.put("/api/merchants/" + merchant + "/category", Map.of("categoryId", 12));
        String sql = "select category_id || '/' || category_source from transaction where id = ?";
        assertThat(jdbc.queryForObject(sql, String.class, in)).isEqualTo("12/USER");   // a refund of the 300 out

        jan.put("/api/transactions/" + out + "/internal", Map.of("internal", true));
        assertThat(jdbc.queryForObject(sql, String.class, in)).isEqualTo("13/DIRECTION");   // nothing left to refund

        jan.put("/api/transactions/" + out + "/internal", Map.of("internal", false));
        assertThat(jdbc.queryForObject(sql, String.class, in)).isEqualTo("12/USER");
    }

    @Test
    void barsAddUpToSpendingEvenWithABigRefund() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-months.csv");
        // An October café payment refunded in November, bigger than November's café spending.
        jdbc.update("""
                insert into transaction (household_id, account_id, import_batch_id, booking_date, amount_minor, currency,
                                         raw_key, dedup_key, merchant_id, category_id, category_source)
                select household_id, account_id, import_batch_id, date '2026-11-20', 8000, currency,
                       '\\x01'::bytea, '\\x02'::bytea, merchant_id, category_id, category_source
                  from transaction where amount_minor = -5500""");

        JsonNode nov = summary(jan, "?month=2026-11");
        long bars = 0;
        for (JsonNode c : nov.get("categories")) {
            bars += c.get("amountMinor").asLong();
        }
        assertThat(bars).isEqualTo(nov.get("spendingMinor").asLong());
        assertThat(categories(nov)).endsWith("EATING_OUT=-2500");
    }

    @Test
    void rejectsABadMonth() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        assertThat(jan.get("/api/spending/summary?month=listopad").status()).isEqualTo(400);
        assertThat(jan.put("/api/transactions/1/internal", Map.of()).status()).isEqualTo(400);
    }

    @Test
    void logsNoAmountsOrNames(CapturedOutput output) throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-months.csv");
        jan.put("/api/transactions/" + transactionId(-100_000) + "/internal", Map.of("internal", true));
        summary(jan, "?month=2026-11");

        assertThat(output.getAll()).doesNotContain("1000.00", "100000", "JAN TESTOWY", "Jan Testowy", "ZABKA",
                "00116000000000000000003333");
    }
}
