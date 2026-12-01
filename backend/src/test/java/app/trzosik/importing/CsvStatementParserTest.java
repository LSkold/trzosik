package app.trzosik.importing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.trzosik.importing.ParsedStatement.BalanceCheck;
import app.trzosik.shared.Money;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class CsvStatementParserTest {

    final CsvStatementParser parser = new CsvStatementParser();

    static byte[] fixture(String name) throws IOException {
        try (InputStream in = CsvStatementParserTest.class.getResourceAsStream("/fixtures/millennium/" + name)) {
            return in.readAllBytes();
        }
    }

    @Test
    void readsBothAccountsFromOneFile() throws IOException {
        ParsedStatement s = parser.parse(fixture("two-accounts.csv"));

        assertThat(s.recipe().name()).isEqualTo("millennium-csv");
        assertThat(s.rows()).hasSize(7);
        assertThat(s.rows().stream().map(r -> r.account().replace(" ", "")).distinct())
                .containsExactly("PL00116000000000000000002222", "PL00116000000000000000001111");
        assertThat(s.balanceCheck()).isEqualTo(BalanceCheck.OK);
    }

    @Test
    void repairsTheShiftedSalaryRow() throws IOException {
        ParsedStatement s = parser.parse(fixture("two-accounts.csv"));

        StatementRow salary = s.rows().getLast();
        assertThat(s.repairedRows()).isEqualTo(1);
        assertThat(salary.amountMinor()).isEqualTo(500_000);
        assertThat(salary.date()).isEqualTo(LocalDate.of(2026, 10, 28));
        assertThat(salary.description()).isEqualTo("WYNAGRODZENIE 10/2026, PREMIA");
        assertThat(salary.balanceMinor()).isEqualTo(600_000);
    }

    @Test
    void debitsAreNegativeAndCreditsPositive() throws IOException {
        List<StatementRow> rows = parser.parse(fixture("two-accounts.csv")).rows();

        assertThat(rows.get(0).amountMinor()).isEqualTo(-9_999);
        assertThat(rows.get(1).amountMinor()).isEqualTo(30_000);
        assertThat(rows.get(2).amountMinor()).isEqualTo(-30_000);
    }

    @Test
    void readsAWindows1250FileWithSemicolons() throws IOException {
        String text = new String(fixture("two-accounts.csv"), StandardCharsets.UTF_8).replace(',', ';');
        ParsedStatement s = parser.parse(text.getBytes(Charset.forName("windows-1250")));

        assertThat(s.rows()).hasSize(7);
        assertThat(s.rows().get(0).currency()).isEqualTo("PLN");
        assertThat(s.balanceCheck()).isEqualTo(BalanceCheck.OK);
    }

    @Test
    void readsATabSeparatedFileWithGarbledPolishLetters() throws IOException {
        // UTF-8 read as Windows-1252 and saved again: "Obciążenia" becomes "ObciÄ…Å¼enia".
        String utf8 = new String(fixture("two-accounts.csv"), StandardCharsets.UTF_8).replace(',', '\t');
        StringBuilder garbled = new StringBuilder();
        for (byte b : utf8.getBytes(StandardCharsets.UTF_8)) {
            String c = new String(new byte[] {b}, Charset.forName("windows-1252"));
            garbled.append(c.equals("\ufffd") ? (char) (b & 0xff) : c.charAt(0)); // Windows keeps unassigned bytes
        }
        assertThat(garbled).contains("ObciÄ…Å¼enia");

        ParsedStatement s = parser.parse(garbled.toString().getBytes(StandardCharsets.UTF_8));
        ParsedStatement clean = parser.parse(utf8.getBytes(StandardCharsets.UTF_8));
        assertThat(s.rows()).hasSize(7);
        assertThat(s.rows().get(5).description()).isEqualTo("SKLEP ŻÓŁTY ŚLĄSK SP. Z O.O. TESTOWO POL 2026-10-29");
        assertThat(s.rows()).as("same rows, so dedup keys match a clean export").isEqualTo(clean.rows());
        assertThat(s.balanceCheck()).isEqualTo(BalanceCheck.OK);
    }

    @Test
    void findsASemicolonHeaderAfterATitleLine() throws IOException {
        String text = "Historia transakcji\n\n"
                + new String(fixture("two-accounts.csv"), StandardCharsets.UTF_8).replace(',', ';');

        assertThat(parser.parse(text.getBytes(StandardCharsets.UTF_8)).rows()).hasSize(7);
    }

    @Test
    void flagsBalancesThatDontAddUp() throws IOException {
        String text = new String(fixture("two-accounts.csv"), StandardCharsets.UTF_8).replace(",-45.20,", ",-46.20,");

        assertThat(parser.parse(text.getBytes(StandardCharsets.UTF_8)).balanceCheck()).isEqualTo(BalanceCheck.MISMATCH);
    }

    @Test
    void keepsAQuoteInsideAnUnquotedValue() throws IOException {
        String text = new String(fixture("two-accounts.csv"), StandardCharsets.UTF_8)
                .replace("APTEKA TESTOWA", "TV 55\" TESTOWY");

        ParsedStatement s = parser.parse(text.getBytes(StandardCharsets.UTF_8));
        assertThat(s.rows()).hasSize(7);
        assertThat(s.rows().get(0).description()).startsWith("TV 55\" TESTOWY");
    }

    @Test
    void readsAZeroAmountRow() throws IOException {
        String zero = "PL00116000000000000000002222,2026-11-05,2026-11-05,OPŁATA,,,OPLATA TESTOWA,0.00,,400.01,PLN\n";
        String text = new String(fixture("two-accounts.csv"), StandardCharsets.UTF_8);
        int afterHeader = text.indexOf('\n') + 1;
        text = text.substring(0, afterHeader) + zero + text.substring(afterHeader);

        ParsedStatement s = parser.parse(text.getBytes(StandardCharsets.UTF_8));
        assertThat(s.rows().get(0).amountMinor()).isZero();
        assertThat(s.repairedRows()).as("only the salary row").isEqualTo(1);
        assertThat(s.balanceCheck()).isEqualTo(BalanceCheck.OK);
    }

    @Test
    void doesNotGuessAtARowWithAMissingAmount() throws IOException {
        // Both amount columns empty: not moved around until something reads, but reported.
        String text = new String(fixture("two-accounts.csv"), StandardCharsets.UTF_8).replace(",-45.20,", ",,");

        assertThatThrownBy(() -> parser.parse(text.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOfSatisfying(ImportException.class, e -> assertThat(e.lines()).containsExactly(7));
    }

    @Test
    void reportsRealFileLineNumbers() throws IOException {
        String text = "\n" + new String(fixture("two-accounts.csv"), StandardCharsets.UTF_8)
                .replace("2026-10-30,2026-10-30", "wczoraj,wczoraj");

        assertThatThrownBy(() -> parser.parse(text.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOfSatisfying(ImportException.class, e -> assertThat(e.lines()).containsExactly(8));
    }

    @Test
    void refusesAnUnknownFormat() {
        byte[] csv = "Data;Kwota;Tytuł\n2026-11-01;-10,00;Test\n".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> parser.parse(csv))
                .isInstanceOfSatisfying(ImportException.class,
                        e -> assertThat(e.code()).isEqualTo(ImportException.Code.UNKNOWN_FORMAT));
    }

    @Test
    void stopsOnARowItCannotRead() throws IOException {
        String text = new String(fixture("two-accounts.csv"), StandardCharsets.UTF_8)
                .replace("2026-10-30,2026-10-30", "wczoraj,wczoraj");

        assertThatThrownBy(() -> parser.parse(text.getBytes(StandardCharsets.UTF_8)))
                .isInstanceOfSatisfying(ImportException.class, e -> {
                    assertThat(e.code()).isEqualTo(ImportException.Code.UNREADABLE_ROWS);
                    assertThat(e.lines()).containsExactly(7);
                });
    }

    @Test
    void parsesPolishAndPlainAmounts() {
        assertThat(Money.parseMinor("1 234,56")).isEqualTo(123_456);
        assertThat(Money.parseMinor("-1234.5")).isEqualTo(-123_450);
        assertThat(Money.parseMinor("1.234,56")).isEqualTo(123_456);
        assertThat(Money.parseMinor("1,234.56")).isEqualTo(123_456);
        assertThat(Money.parseMinor("  ")).isNull();
        assertThatThrownBy(() -> Money.parseMinor("12,345")).isInstanceOf(NumberFormatException.class);
    }
}
