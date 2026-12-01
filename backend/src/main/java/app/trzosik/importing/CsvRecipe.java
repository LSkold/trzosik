package app.trzosik.importing;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * How to read one bank's CSV export (CLAUDE.md §5): which header names hold
 * which field and how dates look. Built-in recipes live in {@link Recipes};
 * milestone 6 adds recipes learned from masked samples.
 *
 * <p>Amounts come either from one signed {@code amount} column or from a
 * {@code debit} (money out) and a {@code credit} (money in) column.
 */
record CsvRecipe(
        String name,
        String bank,
        String bankLabel,
        Map<Field, String> columns,
        List<DateTimeFormatter> dateFormats) {

    enum Field {
        ACCOUNT, DATE, TYPE, COUNTERPARTY_ACCOUNT, COUNTERPARTY, DESCRIPTION, AMOUNT, DEBIT, CREDIT, BALANCE, CURRENCY
    }

    /** Free-text columns, the likely place for an unquoted delimiter. Tried first when repairing a row. */
    static final List<Field> TEXT_FIELDS = List.of(Field.DESCRIPTION, Field.COUNTERPARTY, Field.TYPE);
}
