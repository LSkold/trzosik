package app.trzosik.category;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;

class SuggestionsTest {

    static Long suggest(String name, String description) {
        return suggest(name, description, Map.of());
    }

    static Long suggest(String name, String description, Map<String, Long> byFirstWord) {
        return Suggestions.suggest(name, description, byFirstWord).orElse(null);
    }

    @Test
    void aDictionaryPatternInTheName() {
        assertThat(suggest("Sklep Testowy Biedronka", null)).isEqualTo(CategoryCode.GROCERIES.id);
        // A short pattern must start the text, as when categorizing: "House" here is not the shop.
        assertThat(suggest("Coffee House Testowa", null)).isNull();
        assertThat(suggest("Stacja Testowa BP", null)).isNull();
    }

    @Test
    void theEarlierPatternWinsATie() {
        assertThat(suggest("Jan Testowy", "GOOGLE PLAY")).isEqualTo(CategoryCode.SUBSCRIPTIONS.id);
    }

    @Test
    void theHouseholdsChoiceForAMerchantWithTheSameFirstWord() {
        Map<String, Long> chosen = Map.of("KOWALSKI", CategoryCode.HOME.id);
        assertThat(suggest("Kowalski Hydraulik", "NAPRAWA", chosen)).isEqualTo(CategoryCode.HOME.id);
        assertThat(suggest("Nowak Hydraulik", "NAPRAWA", chosen)).isNull();
        // Last: the dictionary and keywords come first, since a first name links people only loosely.
        assertThat(suggest("Kowalski Biedronka", null, chosen)).isEqualTo(CategoryCode.GROCERIES.id);
        assertThat(suggest("Anna Nowak", "WIZYTA LEKARSKA", Map.of("ANNA", CategoryCode.KIDS.id)))
                .isEqualTo(CategoryCode.HEALTH.id);
    }

    @Test
    void aShortOrCommonFirstWordSaysNothing() {
        assertThat(Suggestions.firstWord("Kowalski Serwis")).isEqualTo("KOWALSKI");
        assertThat(Suggestions.firstWord("Abc Testowe")).isNull();
        assertThat(Suggestions.firstWord("Sklep Zielony")).isNull();
        assertThat(Suggestions.firstWord("")).isNull();
        assertThat(suggest("Sklep Zielony", null, Map.of("SKLEP", CategoryCode.FUN.id))).isNull();
    }

    @Test
    void aDictionaryPatternInTheDescription() {
        assertThat(suggest("Jan Testowy", "ZWROT ZA ZAKUPY BIEDRONKA 12.11")).isEqualTo(CategoryCode.GROCERIES.id);
        assertThat(suggest("Jan Testowy", "OPLATA PLUS ODSETKI")).as("short pattern mid-text").isNull();
        // Card and BLIK noise is skipped, as in a merchant's name, so a short pattern still starts the text.
        assertThat(suggest("Jan Testowy", "PLATNOSC KARTA BP STACJA 12")).isEqualTo(CategoryCode.TRANSPORT.id);
    }

    @Test
    void keywordsInTheNameOrDescription() {
        assertThat(suggest("Wspólnota Testowa", null)).isEqualTo(CategoryCode.HOME.id);
        assertThat(suggest("Jan Testowy", "CZYNSZ ZA 11/2026")).isEqualTo(CategoryCode.HOME.id);
        assertThat(suggest("Firma Testowa", "RATA 7/10 UMOWA 123")).isEqualTo(CategoryCode.LOANS.id);
        assertThat(suggest("Anna Testowa", "Przedszkole - wyżywienie")).isEqualTo(CategoryCode.KIDS.id);
        assertThat(suggest("Jan Testowy", "Wizyta lekarska")).isEqualTo(CategoryCode.HEALTH.id);
    }

    @Test
    void nothingWhenNothingFits() {
        assertThat(suggest("Jan Testowy", "NA ZYCIE")).isNull();
        assertThat(suggest("Jan Testowy", null)).isNull();
        // Whole words only: "GAZETA" is not "GAZ".
        assertThat(suggest("Kiosk Testowy", "GAZETA")).isNull();
    }

    @Test
    void wordsSkipNumbersAndFoldLetters() {
        assertThat(Suggestions.words("Żabka Z1234 Kraków, 12.11")).containsExactly("ZABKA", "KRAKOW");
        assertThat(Suggestions.words(null)).isEmpty();
    }
}
