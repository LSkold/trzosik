package app.trzosik.importing;

import java.util.List;

/** The result of reading one file with a recipe. */
record ParsedStatement(CsvRecipe recipe, List<StatementRow> rows, int repairedRows, BalanceCheck balanceCheck) {

    /** Whether the running balance agrees with the amounts, row by row. */
    enum BalanceCheck {
        /** Every row's balance follows from the previous one and its amount. */
        OK,
        /** The file has balances, but they don't add up: the file may be misread. */
        MISMATCH,
        /** Some rows have no balance, so nothing could be checked. */
        NONE
    }
}
