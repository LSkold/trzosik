package app.trzosik.category;

import static app.trzosik.category.CategoryCode.EATING_OUT;
import static app.trzosik.category.CategoryCode.FUN;
import static app.trzosik.category.CategoryCode.HEALTH;
import static app.trzosik.category.CategoryCode.HOME;
import static app.trzosik.category.CategoryCode.KIDS;
import static app.trzosik.category.CategoryCode.LOANS;
import static app.trzosik.category.CategoryCode.SUBSCRIPTIONS;
import static app.trzosik.category.CategoryCode.TRANSPORT;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The category "Przypisz" highlights for a merchant that has none yet. Plain
 * rules, no AI, the same answer every time; it only suggests, the household
 * still taps. First match wins:
 * <ol>
 *   <li>a dictionary pattern in the merchant's name (same rules as categorizing);</li>
 *   <li>a dictionary pattern in the latest description;</li>
 *   <li>a keyword in the name or description ("CZYNSZ" → Dom i rachunki, "RATA" → Kredyt i raty);</li>
 *   <li>the household's own choice for another merchant whose name starts with
 *       the same word (at least 4 letters, not a common one like "Sklep"), e.g.
 *       "Kowalski Hydraulik" after "Kowalski Serwis". Last, because a first name
 *       ("Anna") is a weak link between two people.</li>
 * </ol>
 */
final class Suggestions {

    /** Whole words only, already folded (upper case, no diacritics). */
    static final Map<String, CategoryCode> KEYWORDS = Map.ofEntries(
            Map.entry("CZYNSZ", HOME), Map.entry("ADMINISTRACJA", HOME), Map.entry("WSPOLNOTA", HOME),
            Map.entry("SPOLDZIELNIA", HOME), Map.entry("PRAD", HOME), Map.entry("GAZ", HOME),
            Map.entry("WODA", HOME), Map.entry("SCIEKI", HOME), Map.entry("SMIECI", HOME),
            Map.entry("OGRZEWANIE", HOME), Map.entry("INTERNET", HOME), Map.entry("MEDIA", HOME),
            Map.entry("RATA", LOANS), Map.entry("RATY", LOANS), Map.entry("KREDYT", LOANS),
            Map.entry("POZYCZKA", LOANS), Map.entry("LEASING", LOANS),
            Map.entry("PRZEDSZKOLE", KIDS), Map.entry("ZLOBEK", KIDS), Map.entry("SZKOLA", KIDS),
            Map.entry("SZKOLNA", KIDS), Map.entry("KIESZONKOWE", KIDS), Map.entry("WYPRAWKA", KIDS),
            Map.entry("LEKARZ", HEALTH), Map.entry("LEKARSKA", HEALTH), Map.entry("STOMATOLOG", HEALTH),
            Map.entry("DENTYSTA", HEALTH), Map.entry("APTEKA", HEALTH), Map.entry("PRZYCHODNIA", HEALTH),
            Map.entry("FIZJOTERAPIA", HEALTH), Map.entry("WIZYTA", HEALTH),
            Map.entry("BILET", TRANSPORT), Map.entry("BILETY", TRANSPORT), Map.entry("PALIWO", TRANSPORT),
            Map.entry("PARKING", TRANSPORT), Map.entry("MYJNIA", TRANSPORT), Map.entry("WARSZTAT", TRANSPORT),
            Map.entry("RESTAURACJA", EATING_OUT), Map.entry("PIZZA", EATING_OUT), Map.entry("PIZZERIA", EATING_OUT),
            Map.entry("KEBAB", EATING_OUT), Map.entry("BISTRO", EATING_OUT), Map.entry("KAWIARNIA", EATING_OUT),
            Map.entry("OBIAD", EATING_OUT),
            Map.entry("ABONAMENT", SUBSCRIPTIONS), Map.entry("SUBSKRYPCJA", SUBSCRIPTIONS),
            Map.entry("KINO", FUN), Map.entry("TEATR", FUN), Map.entry("KONCERT", FUN), Map.entry("BASEN", FUN),
            Map.entry("SILOWNIA", FUN));

    /** Shortest first word that counts as "the same kind of name". */
    static final int MIN_FIRST_WORD = 4;

    /** First words too common to say two merchants are alike ("Sklep Zielony", "Sklep Rowerowy"). */
    static final Set<String> GENERIC = Set.of("SKLEP", "FIRMA", "PRZELEW", "ZAKUP", "PLATNOSC", "USLUGI",
            "HANDEL", "POLSKA", "CENTRUM", "PHU", "PPHU", "STUDIO", "GABINET");

    private Suggestions() {}

    /**
     * @param name        the merchant's display name
     * @param description its latest description, or null
     * @param byFirstWord the household's choices: first word of a chosen merchant's normalized name → category id
     */
    static Optional<Long> suggest(String name, String description, Map<String, Long> byFirstWord) {
        return suggest(name, description, () -> byFirstWord);
    }

    /** As above, with the household's choices built only if a merchant gets that far. */
    static Optional<Long> suggest(String name, String description, Supplier<Map<String, Long>> byFirstWord) {
        List<String> nameWords = words(name);
        List<String> descWords = words(description);
        for (List<String> ws : List.of(nameWords, descWords)) {
            Optional<CategoryCode> fromDictionary = Dictionary.categoryIn(ws);
            if (fromDictionary.isPresent()) {
                return Optional.of(fromDictionary.get().id);
            }
        }
        for (List<String> ws : List.of(nameWords, descWords)) {
            for (String w : ws) {
                CategoryCode c = KEYWORDS.get(w);
                if (c != null) {
                    return Optional.of(c.id);
                }
            }
        }
        String first = firstWord(nameWords);
        if (first != null) {
            return Optional.ofNullable(byFirstWord.get().get(first));
        }
        return Optional.empty();
    }

    /** The first word of a name, as {@link #suggest} compares it; null when it is too short or too common. */
    static String firstWord(String name) {
        return firstWord(words(name));
    }

    private static String firstWord(List<String> words) {
        if (words.isEmpty()) {
            return null;
        }
        String w = words.getFirst();
        return w.length() < MIN_FIRST_WORD || GENERIC.contains(w) ? null : w;
    }

    /**
     * Folded words, without the ones that hold a digit (numbers, dates, store
     * codes) and without the noise a merchant's name drops too ("PLATNOSC KARTA
     * BP" starts with BP, as a name would).
     */
    static List<String> words(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        for (String chunk : MerchantName.fold(text).trim().split("\\s+")) {
            if (chunk.chars().anyMatch(Character::isDigit)) {
                continue;
            }
            for (String w : chunk.split("[^A-Z]+")) {
                if (!w.isEmpty() && !MerchantName.NOISE.contains(w)) {
                    out.add(w);
                }
            }
        }
        return out;
    }
}
