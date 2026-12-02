package app.trzosik.category;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * A merchant's normalized name, worked out by plain rules (CLAUDE.md §5,
 * "Categorization"): upper case, no diacritics, no tokens with digits (card
 * numbers, dates, store numbers), no legal forms, no city names after the
 * first word, at most four words. "Żabka Z1234 Warszawa" → key {@code ZABKA}.
 *
 * @param key     the normalized name; equal keys are the same merchant
 * @param display the same words with their Polish letters, for the screen
 */
public record MerchantName(String key, String display) {

    static final MerchantName UNKNOWN = new MerchantName("BEZ NAZWY", "Bez nazwy");
    private static final int MAX_WORDS = 4;

    /** Legal forms, removed wherever they appear (token sequences, already folded). */
    private static final List<List<String>> LEGAL_FORMS = List.of(
            List.of("SPOLKA", "Z", "OGRANICZONA", "ODPOWIEDZIALNOSCIA"),
            List.of("SPOLKA", "Z", "O", "O"),
            List.of("SP", "Z", "O", "O"),
            List.of("SP", "Z", "OO"),
            List.of("SPOLKA", "AKCYJNA"),
            List.of("SPOLKA", "KOMANDYTOWA"),
            List.of("SPOLKA", "JAWNA"),
            List.of("SP", "J"),
            List.of("SP", "K"),
            List.of("S", "A"));

    /** Legal forms that are only dropped as the last word ("SA" could start a real name). */
    private static final Set<String> TRAILING_LEGAL = Set.of("SA", "SKA", "SP", "LTD", "GMBH", "INC", "LLC", "BV",
            "SARL", "AG", "AB", "OY", "SRO", "KFT");

    /** Words that say nothing about who was paid. */
    private static final Set<String> NOISE = Set.of("WWW", "HTTP", "HTTPS", "PL", "COM", "EU", "NET", "ORG", "POL",
            "POLSKA", "POLAND", "PLATNOSC", "KARTA", "KARTY", "KARTE", "ZAKUP", "TRANSAKCJA", "BLIK", "PLN");

    /** Polish cities, dropped when they are not the first word (terminal names end with the city). */
    private static final Set<String> CITIES = Set.of("WARSZAWA", "KRAKOW", "LODZ", "WROCLAW", "POZNAN", "GDANSK",
            "SZCZECIN", "BYDGOSZCZ", "LUBLIN", "BIALYSTOK", "KATOWICE", "GDYNIA", "CZESTOCHOWA", "RADOM", "TORUN",
            "SOSNOWIEC", "RZESZOW", "KIELCE", "GLIWICE", "OLSZTYN", "ZABRZE", "BIELSKO", "BIALA", "BYTOM", "ZIELONA",
            "GORA", "RYBNIK", "RUDA", "SLASKA", "OPOLE", "TYCHY", "GORZOW", "WIELKOPOLSKI", "ELBLAG", "PLOCK",
            "WALBRZYCH", "TARNOW", "CHORZOW", "KOSZALIN", "KALISZ", "LEGNICA", "GRUDZIADZ", "SLUPSK", "JAWORZNO",
            "PIASECZNO", "PRUSZKOW", "LEGIONOWO", "OTWOCK", "MARKI", "ZABKI", "SOPOT", "WIELICZKA", "GNIEZNO",
            "WARSAW", "CRACOW", "MAZOWIECKI", "MAZ");

    /**
     * Payment processors: when one of them is the counterparty, the shop is
     * in the description ("PayU" → "Allegro ...").
     */
    private static final Set<String> INTERMEDIARIES = Set.of("PAYU", "DOTPAY", "TPAY", "BLUEMEDIA", "BLUE MEDIA",
            "PAYPRO", "PAYPAL", "STRIPE", "ADYEN", "AUTOPAY", "IMOJE", "PAYNOW", "ESPAGO",
            "KRAJOWY INTEGRATOR PLATNOSCI", "PRZELEWY");

    /** The merchant of a transaction: its counterparty, else (or behind a payment processor) its description. */
    public static MerchantName of(String counterparty, String description) {
        MerchantName fromCounterparty = normalize(counterparty);
        if (fromCounterparty != null && !isIntermediary(fromCounterparty.key())) {
            return fromCounterparty;
        }
        MerchantName fromDescription = normalize(description);
        if (fromDescription != null) {
            return fromDescription;
        }
        return fromCounterparty != null ? fromCounterparty : UNKNOWN;
    }

    /** A payment processor's name starts the key ("PAYU UL GRUNWALDZKA", "PAYPAL EUROPE"). */
    private static boolean isIntermediary(String key) {
        for (String i : INTERMEDIARIES) {
            if (key.equals(i) || key.startsWith(i + " ")) {
                return true;
            }
        }
        return false;
    }

    /** The normalized name of one text, or null when nothing is left. */
    static MerchantName normalize(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        List<String> original = new ArrayList<>();
        List<String> folded = new ArrayList<>();
        // A word with a digit goes whole ("Z1234", "K.1", "10/2026"); the rest is split on punctuation ("O.O.", "H&M").
        for (String chunk : text.toUpperCase(Locale.ROOT).trim().split("\\s+")) {
            if (chunk.chars().anyMatch(Character::isDigit)) {
                continue;
            }
            for (String word : chunk.split("[^\\p{L}]+")) {
                if (!word.isEmpty()) {
                    original.add(word);
                    folded.add(fold(word));
                }
            }
        }
        removeLegalForms(original, folded);
        for (int i = folded.size() - 1; i >= 0; i--) {
            String w = folded.get(i);
            if (NOISE.contains(w) || (i > 0 && CITIES.contains(w))) {
                original.remove(i);
                folded.remove(i);
            }
        }
        while (!folded.isEmpty() && TRAILING_LEGAL.contains(folded.getLast())) {
            original.removeLast();
            folded.removeLast();
        }
        if (folded.isEmpty()) {
            return null;
        }
        int n = Math.min(MAX_WORDS, folded.size());
        return new MerchantName(String.join(" ", folded.subList(0, n)),
                titleCase(original.subList(0, n)));
    }

    private static void removeLegalForms(List<String> original, List<String> folded) {
        for (List<String> form : LEGAL_FORMS) {
            for (int i = 0; i + form.size() <= folded.size(); ) {
                if (folded.subList(i, i + form.size()).equals(form)) {
                    folded.subList(i, i + form.size()).clear();
                    original.subList(i, i + form.size()).clear();
                } else {
                    i++;
                }
            }
        }
    }

    /** Upper case without Polish (or other) diacritics: "ŻÓŁTY" → "ZOLTY". */
    static String fold(String text) {
        String upper = text.toUpperCase(Locale.ROOT).replace('Ł', 'L');
        return Normalizer.normalize(upper, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
    }

    private static String titleCase(List<String> words) {
        List<String> out = new ArrayList<>(words.size());
        for (String w : words) {
            out.add(w.length() <= 1 ? w : w.charAt(0) + w.substring(1).toLowerCase(Locale.of("pl")));
        }
        return String.join(" ", out);
    }

    @Override
    public String toString() {
        return "MerchantName[hidden]";
    }
}
