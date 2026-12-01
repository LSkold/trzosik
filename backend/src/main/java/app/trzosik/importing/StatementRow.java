package app.trzosik.importing;

import java.time.LocalDate;

/**
 * One parsed row, still in plain text and only in memory. It is never logged
 * ({@link #toString()} hides everything but the line number).
 */
record StatementRow(
        int line,
        String account,
        LocalDate date,
        long amountMinor,
        String currency,
        String counterpartyAccount,
        String counterparty,
        String description,
        Long balanceMinor) {

    @Override
    public String toString() {
        return "StatementRow[line=" + line + "]";
    }
}
