package app.trzosik.importing;

import app.trzosik.importing.CsvRecipe.Field;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Hand-written recipes (milestone 2). */
final class Recipes {

    private Recipes() {}

    /** Bank Millennium "Historia transakcji" CSV export. One file can hold several accounts. */
    static final CsvRecipe MILLENNIUM = new CsvRecipe(
            "millennium-csv",
            "MILLENNIUM",
            "Millennium",
            columns(
                    Field.ACCOUNT, "Numer rachunku/karty",
                    Field.DATE, "Data transakcji",
                    Field.TYPE, "Rodzaj transakcji",
                    Field.COUNTERPARTY_ACCOUNT, "Na konto/Z konta",
                    Field.COUNTERPARTY, "Odbiorca/Zleceniodawca",
                    Field.DESCRIPTION, "Opis",
                    Field.DEBIT, "Obciążenia",
                    Field.CREDIT, "Uznania",
                    Field.BALANCE, "Saldo",
                    Field.CURRENCY, "Waluta"),
            List.of(DateTimeFormatter.ISO_LOCAL_DATE, DateTimeFormatter.ofPattern("dd.MM.yyyy"),
                    DateTimeFormatter.ofPattern("dd-MM-yyyy")));

    static final List<CsvRecipe> ALL = List.of(MILLENNIUM);

    private static Map<Field, String> columns(Object... pairs) {
        Map<Field, String> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((Field) pairs[i], (String) pairs[i + 1]);
        }
        return map;
    }
}
