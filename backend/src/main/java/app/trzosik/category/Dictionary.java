package app.trzosik.category;

import static app.trzosik.category.CategoryCode.CLOTHES;
import static app.trzosik.category.CategoryCode.EATING_OUT;
import static app.trzosik.category.CategoryCode.FUN;
import static app.trzosik.category.CategoryCode.GROCERIES;
import static app.trzosik.category.CategoryCode.HEALTH;
import static app.trzosik.category.CategoryCode.HOME;
import static app.trzosik.category.CategoryCode.KIDS;
import static app.trzosik.category.CategoryCode.LOANS;
import static app.trzosik.category.CategoryCode.ONLINE;
import static app.trzosik.category.CategoryCode.SUBSCRIPTIONS;
import static app.trzosik.category.CategoryCode.TRANSPORT;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Built-in merchant patterns (CLAUDE.md §5, "Categorization"). Plain data, no
 * AI: a pattern is one or more words of a normalized name ({@link MerchantName#key()}).
 *
 * <p>Matching rules, so the result is always the same:
 * <ul>
 *   <li>the pattern's words must appear one after another in the name;</li>
 *   <li>a pattern under 6 letters (e.g. "BP", "KFC", "HOUSE") must start the name;</li>
 *   <li>the longest matching pattern wins ("UBER EATS" beats "UBER"); on a tie, the one that starts
 *       earlier in the name ("GOOGLE GEMINI" is Google, not the Gemini pharmacy), then the earlier entry.</li>
 * </ul>
 * A match also renames the merchant to the entry's name, so "ZABKA POLSKA" and
 * "ZABKA" are one merchant, except for kinds of places ("Restauracja Pod Lipą").
 */
final class Dictionary {

    /**
     * One known merchant. {@code sensitive}: never named in notifications (e.g. a pharmacy).
     * {@code rename}: false for a kind of place ("Restauracja"), so different
     * restaurants stay different merchants.
     */
    record Entry(String name, CategoryCode category, boolean sensitive, boolean rename, List<List<String>> patterns) {}

    record Match(Entry entry, MerchantName name) {}

    private static final List<Entry> ENTRIES = new ArrayList<>();

    static {
        // Spożywcze
        add("Żabka", GROCERIES, "ZABKA");
        add("Biedronka", GROCERIES, "BIEDRONKA", "JERONIMO MARTINS");
        add("Lidl", GROCERIES, "LIDL");
        add("Kaufland", GROCERIES, "KAUFLAND");
        add("Carrefour", GROCERIES, "CARREFOUR");
        add("Auchan", GROCERIES, "AUCHAN");
        add("Netto", GROCERIES, "NETTO");
        add("Aldi", GROCERIES, "ALDI");
        add("Dino", GROCERIES, "DINO");
        add("Stokrotka", GROCERIES, "STOKROTKA");
        add("Lewiatan", GROCERIES, "LEWIATAN");
        add("Polomarket", GROCERIES, "POLOMARKET");
        add("Intermarché", GROCERIES, "INTERMARCHE");
        add("Frisco", GROCERIES, "FRISCO");
        add("Społem", GROCERIES, "SPOLEM");
        add("Makro", GROCERIES, "MAKRO");
        add("Selgros", GROCERIES, "SELGROS");
        add("Delikatesy Centrum", GROCERIES, "DELIKATESY CENTRUM");
        add("Groszek", GROCERIES, "GROSZEK");
        add("Topaz", GROCERIES, "TOPAZ");
        kind("Piekarnia", GROCERIES, false, "PIEKARNIA");
        // Zakupy online
        add("Allegro", ONLINE, "ALLEGRO");
        add("Amazon", ONLINE, "AMAZON", "AMZN");
        add("AliExpress", ONLINE, "ALIEXPRESS");
        add("Temu", ONLINE, "TEMU");
        add("Shein", ONLINE, "SHEIN");
        add("Media Expert", ONLINE, "MEDIA EXPERT");
        add("RTV Euro AGD", ONLINE, "RTV EURO AGD");
        add("x-kom", ONLINE, "X KOM");
        add("Morele", ONLINE, "MORELE");
        add("Empik", ONLINE, "EMPIK");
        add("InPost", ONLINE, "INPOST");
        // Restauracje i jedzenie na wynos
        add("McDonald's", EATING_OUT, "MCDONALDS", "MCDONALD", "MC DONALDS");
        add("KFC", EATING_OUT, "KFC");
        add("Burger King", EATING_OUT, "BURGER KING");
        add("Pizza Hut", EATING_OUT, "PIZZA HUT");
        add("Domino's", EATING_OUT, "DOMINOS", "DOMINO S");
        add("Starbucks", EATING_OUT, "STARBUCKS");
        add("Costa Coffee", EATING_OUT, "COSTA COFFEE");
        add("Subway", EATING_OUT, "SUBWAY");
        add("North Fish", EATING_OUT, "NORTH FISH");
        add("Pyszne.pl", EATING_OUT, "PYSZNE");
        add("Uber Eats", EATING_OUT, "UBER EATS");
        add("Glovo", EATING_OUT, "GLOVO");
        add("Wolt", EATING_OUT, "WOLT");
        add("Bolt Food", EATING_OUT, "BOLT FOOD");
        kind("Restauracja", EATING_OUT, false, "RESTAURACJA");
        kind("Kawiarnia", EATING_OUT, false, "KAWIARNIA");
        // Transport i paliwo
        add("Orlen", TRANSPORT, "ORLEN", "PKN ORLEN");
        add("BP", TRANSPORT, "BP");
        add("Shell", TRANSPORT, "SHELL");
        add("Circle K", TRANSPORT, "CIRCLE K");
        add("Moya", TRANSPORT, "MOYA");
        add("Amic", TRANSPORT, "AMIC");
        add("Lotos", TRANSPORT, "LOTOS");
        add("Uber", TRANSPORT, "UBER");
        add("Bolt", TRANSPORT, "BOLT");
        add("FreeNow", TRANSPORT, "FREENOW", "FREE NOW");
        add("PKP Intercity", TRANSPORT, "INTERCITY", "PKP");
        add("Koleje", TRANSPORT, "KOLEJE");
        add("Jakdojade", TRANSPORT, "JAKDOJADE");
        add("SkyCash", TRANSPORT, "SKYCASH");
        add("moBILET", TRANSPORT, "MOBILET");
        add("Autostrada", TRANSPORT, "AUTOSTRADA");
        kind("Parking", TRANSPORT, false, "PARKING");
        // Dom i rachunki
        add("PGE", HOME, "PGE");
        add("Tauron", HOME, "TAURON");
        add("Enea", HOME, "ENEA");
        add("Energa", HOME, "ENERGA");
        add("PGNiG", HOME, "PGNIG");
        add("E.ON", HOME, "E ON", "INNOGY");
        add("Veolia", HOME, "VEOLIA");
        add("Orange", HOME, "ORANGE");
        add("Play", HOME, "PLAY");
        add("Plus", HOME, "POLKOMTEL", "PLUS");
        add("T-Mobile", HOME, "T MOBILE");
        add("UPC", HOME, "UPC");
        add("Vectra", HOME, "VECTRA");
        add("Netia", HOME, "NETIA");
        add("IKEA", HOME, "IKEA");
        add("Castorama", HOME, "CASTORAMA");
        add("Leroy Merlin", HOME, "LEROY MERLIN");
        add("OBI", HOME, "OBI");
        add("Jysk", HOME, "JYSK");
        add("Action", HOME, "ACTION");
        // Zdrowie (sensitive: never named in notifications, CLAUDE.md §7)
        sensitive("Apteka", HEALTH, "APTEKA", "DOZ", "SUPER PHARM", "ZIKO", "GEMINI");
        sensitive("Lux Med", HEALTH, "LUX MED", "LUXMED");
        sensitive("Medicover", HEALTH, "MEDICOVER");
        sensitive("Enel-Med", HEALTH, "ENEL MED");
        sensitive("Diagnostyka", HEALTH, "DIAGNOSTYKA", "ALAB", "SYNEVO");
        kind("Stomatolog", HEALTH, true, "STOMATOLOG", "STOMATOLOGIA", "DENTAL");
        add("Rossmann", HEALTH, "ROSSMANN");
        add("Hebe", HEALTH, "HEBE");
        // Dzieci
        add("Smyk", KIDS, "SMYK");
        kind("Przedszkole", KIDS, false, "PRZEDSZKOLE");
        kind("Szkoła", KIDS, false, "SZKOLA");
        // Ubrania
        add("Zalando", CLOTHES, "ZALANDO");
        add("Reserved", CLOTHES, "RESERVED");
        add("Sinsay", CLOTHES, "SINSAY");
        add("Cropp", CLOTHES, "CROPP");
        add("House", CLOTHES, "HOUSE");
        add("Mohito", CLOTHES, "MOHITO");
        add("LPP", CLOTHES, "LPP");
        add("H&M", CLOTHES, "H M", "H AND M", "HM");
        add("Zara", CLOTHES, "ZARA");
        add("Pepco", CLOTHES, "PEPCO");
        add("CCC", CLOTHES, "CCC");
        add("Deichmann", CLOTHES, "DEICHMANN");
        add("TK Maxx", CLOTHES, "TK MAXX");
        add("Vinted", CLOTHES, "VINTED");
        // Rozrywka i hobby
        add("Decathlon", FUN, "DECATHLON");
        add("Cinema City", FUN, "CINEMA CITY");
        add("Helios", FUN, "HELIOS");
        add("Multikino", FUN, "MULTIKINO");
        add("Steam", FUN, "STEAM", "VALVE");
        add("PlayStation", FUN, "PLAYSTATION", "SONY INTERACTIVE");
        add("Biletomat", FUN, "EBILET", "BILETOMAT", "GOING");
        // Subskrypcje
        add("Netflix", SUBSCRIPTIONS, "NETFLIX");
        add("Spotify", SUBSCRIPTIONS, "SPOTIFY");
        add("HBO Max", SUBSCRIPTIONS, "HBO");
        add("Disney+", SUBSCRIPTIONS, "DISNEY");
        add("YouTube", SUBSCRIPTIONS, "YOUTUBE");
        add("Apple", SUBSCRIPTIONS, "APPLE");
        add("Google", SUBSCRIPTIONS, "GOOGLE");
        add("Microsoft", SUBSCRIPTIONS, "MICROSOFT");
        add("Canal+", SUBSCRIPTIONS, "CANAL");
        add("Player", SUBSCRIPTIONS, "PLAYER");
        add("Audioteka", SUBSCRIPTIONS, "AUDIOTEKA");
        add("Legimi", SUBSCRIPTIONS, "LEGIMI");
        // Kredyt i raty
        add("Rata kredytu", LOANS, "RATA KREDYTU", "SPLATA KREDYTU", "SPLATA RATY");
        add("Santander Consumer", LOANS, "SANTANDER CONSUMER");
        add("Allegro Pay", LOANS, "ALLEGRO PAY");
        add("PayPo", LOANS, "PAYPO");
    }

    private Dictionary() {}

    private static void add(String name, CategoryCode category, String... patterns) {
        ENTRIES.add(new Entry(name, category, false, true, parse(patterns)));
    }

    private static void sensitive(String name, CategoryCode category, String... patterns) {
        ENTRIES.add(new Entry(name, category, true, true, parse(patterns)));
    }

    /** A kind of place: categorized, but each one keeps its own name. */
    private static void kind(String name, CategoryCode category, boolean sensitive, String... patterns) {
        ENTRIES.add(new Entry(name, category, sensitive, false, parse(patterns)));
    }

    private static List<List<String>> parse(String... patterns) {
        return Arrays.stream(patterns).map(p -> List.of(p.split(" "))).toList();
    }

    static List<Entry> entries() {
        return List.copyOf(ENTRIES);
    }

    /** The entry for a normalized name, if any (see the class comment for the rules). */
    static Optional<Match> match(MerchantName name) {
        List<String> words = List.of(name.key().split(" "));
        Entry best = null;
        int bestLength = 0;
        int bestStart = Integer.MAX_VALUE;
        for (Entry e : ENTRIES) {
            for (List<String> pattern : e.patterns()) {
                int start = start(words, pattern);
                if (start < 0) {
                    continue;
                }
                if (pattern.size() > bestLength || (pattern.size() == bestLength && start < bestStart)) {
                    best = e;
                    bestLength = pattern.size();
                    bestStart = start;
                }
            }
        }
        if (best == null) {
            return Optional.empty();
        }
        if (!best.rename()) {
            return Optional.of(new Match(best, name));
        }
        MerchantName canonical = MerchantName.normalize(best.name());
        return Optional.of(new Match(best, new MerchantName(canonical.key(), best.name())));
    }

    /**
     * Only a hint for "Przypisz" (never assigns): the category the same rules
     * as {@link #match} pick in any list of words, such as a transaction's
     * description ("ZAKUPY W BIEDRONKA 123" points to Spożywcze). A short
     * pattern still has to start the text, so "COFFEE HOUSE" is not House.
     */
    static Optional<CategoryCode> categoryIn(List<String> words) {
        CategoryCode best = null;
        int bestLength = 0;
        int bestStart = Integer.MAX_VALUE;
        for (Entry e : ENTRIES) {
            for (List<String> pattern : e.patterns()) {
                int start = start(words, pattern);
                if (start < 0) {
                    continue;
                }
                if (pattern.size() > bestLength || (pattern.size() == bestLength && start < bestStart)) {
                    best = e.category();
                    bestLength = pattern.size();
                    bestStart = start;
                }
            }
        }
        return Optional.ofNullable(best);
    }

    /** Where the pattern starts in the name, or -1. */
    private static int start(List<String> words, List<String> pattern) {
        boolean shortPattern = String.join("", pattern).length() < 6;
        int last = shortPattern ? 0 : words.size() - pattern.size();
        for (int i = 0; i <= last && i + pattern.size() <= words.size(); i++) {
            if (words.subList(i, i + pattern.size()).equals(pattern)) {
                return i;
            }
        }
        return -1;
    }
}
