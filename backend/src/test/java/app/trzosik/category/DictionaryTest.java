package app.trzosik.category;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DictionaryTest {

    static Optional<Dictionary.Match> match(String description) {
        return Dictionary.match(MerchantName.of("", description));
    }

    static CategoryCode category(String description) {
        return match(description).map(m -> m.entry().category()).orElse(null);
    }

    @Test
    void knownChainsGetTheirCategoryAndOneName() {
        Dictionary.Match zabka = match("ZABKA Z1234 WARSZAWA POL").orElseThrow();
        assertThat(zabka.entry().category()).isEqualTo(CategoryCode.GROCERIES);
        assertThat(zabka.name().display()).isEqualTo("Żabka");
        assertThat(match("ZABKA POLSKA SP Z O O").orElseThrow().name()).isEqualTo(zabka.name());

        assertThat(category("JERONIMO MARTINS POLSKA BIEDRONKA 123")).isEqualTo(CategoryCode.GROCERIES);
        assertThat(category("ORLEN STACJA NR 123")).isEqualTo(CategoryCode.TRANSPORT);
        assertThat(category("NETFLIX.COM")).isEqualTo(CategoryCode.SUBSCRIPTIONS);
        assertThat(category("ALLEGRO.PL")).isEqualTo(CategoryCode.ONLINE);
    }

    @Test
    void theLongestPatternWins() {
        assertThat(category("UBER EATS")).isEqualTo(CategoryCode.EATING_OUT);
        assertThat(category("UBER TRIP")).isEqualTo(CategoryCode.TRANSPORT);
        assertThat(category("ALLEGRO PAY")).isEqualTo(CategoryCode.LOANS);
    }

    @Test
    void onATieTheEarlierWordWins() {
        assertThat(category("GOOGLE GEMINI")).isEqualTo(CategoryCode.SUBSCRIPTIONS);
        assertThat(category("APTEKA GEMINI TESTOWO")).isEqualTo(CategoryCode.HEALTH);
    }

    @Test
    void shortPatternsOnlyMatchAtTheStart() {
        assertThat(category("BP STACJA TESTOWA")).isEqualTo(CategoryCode.TRANSPORT);
        assertThat(category("FIRMA BP TESTOWA")).isNull();
        assertThat(category("HOUSE TESTOWO")).isEqualTo(CategoryCode.CLOTHES);
        assertThat(category("COFFEE HOUSE")).isNull();
    }

    @Test
    void longPatternsMatchAnywhere() {
        assertThat(category("PUNKT APTEKA TESTOWA")).isEqualTo(CategoryCode.HEALTH);
    }

    @Test
    void healthPlacesAreSensitive() {
        assertThat(match("APTEKA TESTOWA").orElseThrow().entry().sensitive()).isTrue();
        assertThat(match("ZABKA").orElseThrow().entry().sensitive()).isFalse();
    }

    @Test
    void kindsOfPlacesKeepTheirOwnName() {
        Dictionary.Match cafe = match("KAWIARNIA PRZYKLADOWA TESTOWO POL 2026-11-01").orElseThrow();
        assertThat(cafe.entry().category()).isEqualTo(CategoryCode.EATING_OUT);
        assertThat(cafe.name().display()).isEqualTo("Kawiarnia Przykladowa Testowo");
    }

    @Test
    void unknownNamesDoNotMatch() {
        assertThat(match("SKLEP ZOLTY SLASK")).isEmpty();
        assertThat(Dictionary.match(MerchantName.of("JAN TESTOWY", ""))).isEmpty();
    }

    @Test
    void everyPatternIsListedOnceAndIsAlreadyNormalized() {
        Set<List<String>> seen = new HashSet<>();
        for (Dictionary.Entry e : Dictionary.entries()) {
            assertThat(e.category()).as(e.name()).isNotIn(CategoryCode.INCOME, CategoryCode.UNCATEGORIZED);
            for (List<String> pattern : e.patterns()) {
                assertThat(seen.add(pattern)).as("duplicate pattern %s", pattern).isTrue();
                String joined = String.join(" ", pattern);
                MerchantName normalized = MerchantName.normalize(joined);
                assertThat(normalized).as(joined).isNotNull();
                assertThat(normalized.key()).as("pattern %s is not in normalized form", joined).isEqualTo(joined);
            }
        }
    }
}
