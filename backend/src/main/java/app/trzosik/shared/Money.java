package app.trzosik.shared;

import java.math.BigDecimal;

/** Parsing amounts from bank files into grosze. Never uses floating point. */
public final class Money {

    private Money() {}

    /**
     * Parses "1 234,56", "-1234.56", "1.234,56" or "1,234.56" into minor units.
     * Returns {@code null} for a blank value; throws {@link NumberFormatException}
     * for anything else that is not an amount with at most two decimals.
     */
    public static Long parseMinor(String text) {
        if (text == null) {
            return null;
        }
        String s = text.replace(" ", "").replace(" ", "").replace(" ", "").replace("'", "").trim();
        if (s.isEmpty()) {
            return null;
        }
        int comma = s.lastIndexOf(',');
        int dot = s.lastIndexOf('.');
        if (comma >= 0 && dot >= 0) {
            // The later separator is the decimal one; the other groups thousands.
            s = comma > dot ? s.replace(".", "").replace(',', '.') : s.replace(",", "");
        } else if (comma >= 0) {
            s = s.replace(',', '.');
        }
        if (!s.matches("[+-]?\\d+(\\.\\d{1,2})?")) {
            throw new NumberFormatException("Not an amount");
        }
        return new BigDecimal(s).movePointRight(2).longValueExact();
    }
}
