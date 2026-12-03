package app.trzosik.category;

import static org.assertj.core.api.Assertions.assertThat;

import app.trzosik.Browser;
import app.trzosik.Browser.Response;
import app.trzosik.IntegrationTest;
import app.trzosik.auth.TotpCodes;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MockMvc;

@ExtendWith(OutputCaptureExtension.class)
class CategorizationTest extends IntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    CategoryBackfill backfill;

    Browser member(String household, String email) throws Exception {
        Browser b = new Browser(mvc);
        b.post("/api/setup", Map.of("householdName", household, "displayName", "Jan",
                "email", email, "password", "Testowe-Haslo-123"));
        String secret = b.post("/api/auth/totp/setup", null).body().get("secret").asText();
        b.post("/api/auth/totp/confirm", Map.of("code", TotpCodes.at(secret, clock.instant())));
        return b;
    }

    static byte[] fixture(String name) throws IOException {
        try (InputStream in = CategorizationTest.class.getResourceAsStream("/fixtures/millennium/" + name)) {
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

    /** amount → "CATEGORY_CODE/SOURCE" for every stored transaction. */
    Map<Long, String> categoriesByAmount() {
        Map<Long, String> out = new HashMap<>();
        jdbc.query("""
                select t.amount_minor, c.code, t.category_source from transaction t join category c on c.id = t.category_id""",
                rs -> {
                    out.put(rs.getLong(1), rs.getString(2) + "/" + rs.getString(3));
                });
        return out;
    }

    JsonNode uncategorized(Browser b) throws Exception {
        Response r = b.get("/api/merchants/uncategorized");
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().get("total").asInt()).isEqualTo(r.body().get("merchants").size());
        return r.body().get("merchants");
    }

    @Test
    void importGivesEveryTransactionAMerchantAndACategory() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-accounts.csv");

        assertThat(jdbc.queryForObject("select count(*) from transaction where merchant_id is null or category_id is null",
                Integer.class)).isZero();
        assertThat(categoriesByAmount()).containsEntry(-9999L, "HEALTH/DICTIONARY")      // APTEKA TESTOWA
                .containsEntry(-1250L, "EATING_OUT/DICTIONARY")                          // KAWIARNIA PRZYKLADOWA
                .containsEntry(-4520L, "UNCATEGORIZED/NONE")                             // SKLEP ŻÓŁTY ŚLĄSK
                .containsEntry(500000L, "INCOME/DIRECTION")                              // FIRMA TESTOWA (salary)
                .containsEntry(-30000L, "UNCATEGORIZED/NONE")                            // JAN TESTOWY, money out
                .containsEntry(30000L, "INCOME/DIRECTION");                              // JAN TESTOWY, money in
        // The two coffees are one merchant; the pharmacy is marked sensitive.
        assertThat(jdbc.queryForObject("select count(distinct merchant_id) from transaction where amount_minor = -1250",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select m.is_sensitive from merchant m join transaction t on t.merchant_id = m.id
                 where t.amount_minor = -9999""", Boolean.class)).isTrue();
    }

    @Test
    void textsAreKeptOnlyUntilTheCategoryIsKnown() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-accounts.csv");

        assertThat(jdbc.queryForObject("""
                select count(*) from transaction where category_source in ('DICTIONARY', 'DIRECTION')
                   and (description_enc is not null or counterparty_enc is not null)""",
                Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                select count(*) from transaction where category_source = 'NONE' and description_enc is null
                   and not is_internal""",
                Integer.class)).isZero();
    }

    @Test
    void listsMerchantsWithoutACategoryWithTheirLatestDescription() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-accounts.csv");

        // The 300 zł between our own two accounts (JAN TESTOWY) is a transfer, not waiting for a category.
        JsonNode list = uncategorized(jan);
        assertThat(list).hasSize(1);
        Map<String, JsonNode> byName = new HashMap<>();
        list.forEach(m -> byName.put(m.get("name").asText(), m));
        assertThat(byName).containsOnlyKeys("Sklep Żółty Śląsk Testowo");
        JsonNode shop = byName.get("Sklep Żółty Śląsk Testowo");
        assertThat(shop.get("count").asInt()).isEqualTo(1);
        assertThat(shop.get("totalMinor").asLong()).isEqualTo(-4520);
        assertThat(shop.get("lastDate").asText()).isEqualTo("2026-10-30");
        assertThat(shop.get("example").asText()).startsWith("SKLEP ŻÓŁTY ŚLĄSK");
        assertThat(shop.get("suggestedCategoryId").isNull()).as("nothing fits, so no hint").isTrue();
    }

    @Test
    void suggestsACategoryAndLearnsFromChoicesChangedLater() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "hints.csv");
        long service = merchantOf(-10000);

        Map<Long, JsonNode> byAmount = new HashMap<>();
        uncategorized(jan).forEach(m -> byAmount.put(m.get("totalMinor").asLong(), m));
        assertThat(byAmount).containsOnlyKeys(-15000L, -10000L, -5000L);
        assertThat(byAmount.get(-5000L).get("suggestedCategoryId").asLong()).as("CZYNSZ in the title")
                .isEqualTo(CategoryCode.HOME.id);
        assertThat(byAmount.get(-15000L).get("suggestedCategoryId").isNull()).isTrue();
        assertThat(categoriesByAmount()).as("a hint is never applied by itself")
                .containsEntry(-5000L, "UNCATEGORIZED/NONE");

        jan.put("/api/merchants/" + service + "/category", Map.of("categoryId", CategoryCode.FUN.id));
        assertThat(hintFor(jan, -15000)).as("same first word as a merchant we chose for").isEqualTo(CategoryCode.FUN.id);

        // Changed after it was assigned (from the transactions list): all its payments follow.
        Response changed = jan.put("/api/merchants/" + service + "/category", Map.of("categoryId", CategoryCode.HOME.id));
        assertThat(changed.status()).isEqualTo(200);
        assertThat(changed.body().get("updated").asInt()).isEqualTo(1);
        assertThat(categoriesByAmount()).containsEntry(-10000L, "HOME/USER");
        assertThat(hintFor(jan, -15000)).isEqualTo(CategoryCode.HOME.id);
    }

    long hintFor(Browser b, long totalMinor) throws Exception {
        for (JsonNode m : uncategorized(b)) {
            if (m.get("totalMinor").asLong() == totalMinor) {
                return m.get("suggestedCategoryId").asLong();
            }
        }
        throw new AssertionError("no merchant with " + totalMinor);
    }

    @Test
    void aChoiceAppliesToPastAndFutureTransactionsOfTheMerchant() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-accounts.csv");
        long shop = merchantOf(-4520);

        Response chosen = jan.put("/api/merchants/" + shop + "/category", Map.of("categoryId", CategoryCode.GROCERIES.id));
        assertThat(chosen.status()).isEqualTo(200);
        assertThat(chosen.body().get("updated").asInt()).isEqualTo(1);
        assertThat(categoriesByAmount()).containsEntry(-4520L, "GROCERIES/USER");
        assertThat(jdbc.queryForObject("select description_enc is null and counterparty_enc is null from transaction"
                + " where amount_minor = -4520", Boolean.class)).as("raw texts deleted once categorized").isTrue();
        assertThat(uncategorized(jan)).isEmpty();

        importFile(jan, "overlap.csv"); // adds SKLEP ŻÓŁTY ŚLĄSK for -20.00
        assertThat(categoriesByAmount()).containsEntry(-2000L, "GROCERIES/USER");
        assertThat(merchantOf(-2000)).isEqualTo(shop);
    }

    @Test
    void theHouseholdsChoiceBeatsTheDictionary() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-accounts.csv");

        jan.put("/api/merchants/" + merchantOf(-1250) + "/category", Map.of("categoryId", CategoryCode.FUN.id));
        assertThat(categoriesByAmount()).containsEntry(-1250L, "FUN/USER");
    }

    @Test
    void aChoiceCoversRefundsButNotBiggerMoneyIn() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-accounts.csv");
        long person = merchantOf(-30000); // JAN TESTOWY: −300 out, +300 in
        // Not transfers between our accounts here: someone paid 300 and gave it back.
        for (long amount : new long[] {-30000, 30000}) {
            long id = jdbc.queryForObject("select id from transaction where amount_minor = ?", Long.class, amount);
            jan.put("/api/transactions/" + id + "/internal", Map.of("internal", false));
        }

        jan.put("/api/merchants/" + person + "/category", Map.of("categoryId", CategoryCode.OTHER.id));
        assertThat(categoriesByAmount()).containsEntry(-30000L, "OTHER/USER")
                .as("+300 back from someone paid 300 is a refund").containsEntry(30000L, "OTHER/USER");
        assertThat(categoriesByAmount()).as("salary stays income").containsEntry(500000L, "INCOME/DIRECTION");
    }

    @Test
    void choosingZdrowieMarksTheMerchantSensitive() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-accounts.csv");
        long shop = merchantOf(-4520);

        jan.put("/api/merchants/" + shop + "/category", Map.of("categoryId", CategoryCode.HEALTH.id));
        assertThat(jdbc.queryForObject("select is_sensitive from merchant where id = ?", Boolean.class, shop)).isTrue();

        // A wrong tap undone from the list: no longer sensitive. A pharmacy stays sensitive whatever is picked.
        jan.put("/api/merchants/" + shop + "/category", Map.of("categoryId", CategoryCode.GROCERIES.id));
        assertThat(jdbc.queryForObject("select is_sensitive from merchant where id = ?", Boolean.class, shop)).isFalse();
        long pharmacy = merchantOf(-9999);
        jan.put("/api/merchants/" + pharmacy + "/category", Map.of("categoryId", CategoryCode.OTHER.id));
        assertThat(jdbc.queryForObject("select is_sensitive from merchant where id = ?", Boolean.class, pharmacy))
                .isTrue();
    }

    @Test
    void skippedMerchantsCanBeLeftOutOfTheList() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-accounts.csv");
        long shop = merchantOf(-4520);
        // Unmark the transfer between our accounts so a second merchant waits in the list.
        long transfer = jdbc.queryForObject("select id from transaction where amount_minor = -30000", Long.class);
        jan.put("/api/transactions/" + transfer + "/internal", Map.of("internal", false));

        Response r = jan.get("/api/merchants/uncategorized?exclude=" + shop);
        assertThat(r.body().get("total").asInt()).isEqualTo(2);
        assertThat(r.body().get("merchants")).hasSize(1);
        assertThat(r.body().get("merchants").get(0).get("name").asText()).isEqualTo("Jan Testowy");
    }

    @Test
    void reImportingAnOverlapCreatesNoEmptyMerchants() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-accounts.csv");
        jdbc.update("delete from merchant where id not in (select merchant_id from transaction where merchant_id is not null)");
        // Rename stored merchants so the overlapping rows would map to new ones if they were categorized again.
        jdbc.update("update merchant set name_key = sha256(name_key)");

        importFile(jan, "overlap.csv");

        assertThat(jdbc.queryForObject("""
                select count(*) from merchant m
                 where not exists (select 1 from transaction t where t.merchant_id = m.id)""", Integer.class)).isZero();
    }

    @Test
    void rowsWithoutAUsableNameGetNoSharedMerchant() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        byte[] file = new String(fixture("two-accounts.csv"), StandardCharsets.UTF_8)
                .replace("SKLEP ŻÓŁTY ŚLĄSK SP. Z O.O.  TESTOWO POL 2026-10-29", "123456 2026-10-29")
                .getBytes(StandardCharsets.UTF_8);
        Response preview = jan.upload("/api/imports", "file", "noname.csv", file);
        jan.post("/api/imports/" + preview.body().get("token").asText() + "/confirm", Map.of("labels", Map.of()));

        assertThat(jdbc.queryForObject("select merchant_id is null from transaction where amount_minor = -4520",
                Boolean.class)).isTrue();
        assertThat(categoriesByAmount()).containsEntry(-4520L, "UNCATEGORIZED/NONE");
        assertThat(uncategorized(jan)).as("nothing to tap for a nameless row").isEmpty();
        assertThat(jdbc.queryForObject("select description_enc is null from transaction where amount_minor = -4520",
                Boolean.class)).as("its texts can never be used, so they are not kept").isTrue();
    }

    @Test
    void onlySpendingCategoriesCanBeChosen() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-accounts.csv");
        String url = "/api/merchants/" + merchantOf(-4520) + "/category";

        assertThat(jan.put(url, Map.of("categoryId", CategoryCode.UNCATEGORIZED.id)).error()).isEqualTo("INVALID_CATEGORY");
        assertThat(jan.put(url, Map.of("categoryId", 999)).error()).isEqualTo("INVALID_CATEGORY");
        assertThat(jan.put(url, Map.of()).error()).isEqualTo("INVALID_CATEGORY");
        assertThat(jan.put(url, Map.of("categoryId", CategoryCode.INCOME.id)).error()).isEqualTo("INVALID_CATEGORY");
        assertThat(jan.put(url, Map.of("categoryId", CategoryCode.OTHER.id)).status()).isEqualTo(200);
    }

    @Test
    void anotherHouseholdCannotSeeOrChangeTheMerchants() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-accounts.csv");
        long shop = merchantOf(-4520);
        // A second household (created directly: setup is only allowed once).
        Browser ola = new Browser(mvc);
        jdbc.update("insert into household (name) values ('Dom Drugi')");
        String invite = jan.post("/api/household/invites", null).body().get("token").asText();
        long otherHousehold = jdbc.queryForObject("select max(id) from household", Long.class);
        jdbc.update("update household_invite set household_id = ?", otherHousehold);
        ola.post("/api/invites/accept", Map.of("token", invite, "displayName", "Ola",
                "email", "ola@example.test", "password", "Testowe-Haslo-123"));
        String secret = ola.post("/api/auth/totp/setup", null).body().get("secret").asText();
        ola.post("/api/auth/totp/confirm", Map.of("code", TotpCodes.at(secret, clock.instant())));

        assertThat(uncategorized(ola)).isEmpty();
        Response r = ola.put("/api/merchants/" + shop + "/category", Map.of("categoryId", CategoryCode.GROCERIES.id));
        assertThat(r.status()).isEqualTo(404);
        assertThat(categoriesByAmount()).containsEntry(-4520L, "UNCATEGORIZED/NONE");
    }

    @Test
    void olderTransactionsAreCategorizedOnStartup() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-accounts.csv");
        Map<Long, String> expected = categoriesByAmount();
        // Rows stored before milestone 3 had texts and no merchant.
        jdbc.update("update transaction set merchant_id = null, category_id = null, category_source = null"
                + " where description_enc is not null");
        jdbc.update("delete from merchant where id not in (select merchant_id from transaction where merchant_id is not null)");

        backfill.run(null);

        assertThat(categoriesByAmount()).isEqualTo(expected);
    }

    @Test
    void aFailedBackfillDoesNotStopTheApp() throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-accounts.csv");
        jdbc.update("update transaction set merchant_id = null, category_id = null, category_source = null,"
                + " description_enc = '\\x0102'::bytea where description_enc is not null");

        backfill.run(null); // the broken ciphertext can't be decrypted

        assertThat(jdbc.queryForObject("select count(*) from transaction where category_source is null",
                Integer.class)).as("left for the next start (transfers keep no texts)").isEqualTo(1);
    }

    @Test
    void logsHoldNoNamesOrAmounts(CapturedOutput output) throws Exception {
        Browser jan = member("Dom Testowy", "jan@example.test");
        importFile(jan, "two-accounts.csv");
        uncategorized(jan);
        jan.put("/api/merchants/" + merchantOf(-4520) + "/category", Map.of("categoryId", CategoryCode.GROCERIES.id));

        String logs = output.getAll().toUpperCase();
        for (String secret : List.of("SKLEP", "ŻÓŁTY", "ZOLTY", "APTEKA", "KAWIARNIA", "TESTOWY", "45.20", "4520")) {
            assertThat(logs).as(secret).doesNotContain(secret.toUpperCase());
        }
    }

    long merchantOf(long amountMinor) {
        return jdbc.queryForObject("select merchant_id from transaction where amount_minor = ? limit 1", Long.class,
                amountMinor);
    }

    @SuppressWarnings("unused")
    private static String utf8(byte[] b) {
        return new String(b, StandardCharsets.UTF_8);
    }
}
