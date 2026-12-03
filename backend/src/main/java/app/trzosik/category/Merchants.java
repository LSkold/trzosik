package app.trzosik.category;

import app.trzosik.household.Accounts;
import app.trzosik.shared.crypto.DataKeys;
import app.trzosik.transaction.Transactions;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The household's merchants: the "Przypisz" list and the household's own
 * category choice, which then applies to every transaction of the merchant,
 * past and future. All queries are scoped by household (CLAUDE.md §8).
 */
@Service
class Merchants {

    private static final Logger log = LoggerFactory.getLogger(Merchants.class);
    static final int LIST_LIMIT = 100;

    record Category(long id, String code, String name, String kind) {}

    /** A merchant waiting for a category: how many transactions, their total and the latest description. */
    record Uncategorized(long id, String name, int count, long totalMinor, LocalDate lastDate, String example,
                         Long suggestedCategoryId) {}

    /** One page of the list; {@code total} counts all such merchants, so the screen knows when more remain. */
    record UncategorizedList(int total, List<Uncategorized> merchants) {}

    static final class NotFound extends RuntimeException {}

    static final class InvalidCategory extends RuntimeException {}

    private final JdbcTemplate jdbc;
    private final DataKeys keys;
    private final Categorizer categorizer;

    Merchants(JdbcTemplate jdbc, DataKeys keys, Categorizer categorizer) {
        this.jdbc = jdbc;
        this.keys = keys;
        this.categorizer = categorizer;
    }

    List<Category> categories() {
        return jdbc.query("select id, code, name_pl, kind from category order by sort",
                (rs, i) -> new Category(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)));
    }

    UncategorizedList uncategorized(long householdId, List<Long> exclude) {
        Long[] skipped = exclude.toArray(Long[]::new);
        Integer total = jdbc.queryForObject("""
                select count(distinct merchant_id) from transaction
                 where household_id = ? and category_source = 'NONE' and merchant_id is not null and not is_internal""",
                Integer.class, householdId);
        record Row(long id, byte[] nameKey, byte[] nameEnc, int count, long total, LocalDate last,
                   byte[] exampleEnc, byte[] exampleDedup) {}
        List<Row> rows = jdbc.query("""
                select m.id, m.name_key, m.name_enc, count(*), sum(t.amount_minor), max(t.booking_date),
                       (array_agg(t.description_enc order by t.booking_date desc, t.id desc)
                            filter (where t.description_enc is not null))[1],
                       (array_agg(t.dedup_key order by t.booking_date desc, t.id desc)
                            filter (where t.description_enc is not null))[1]
                  from transaction t
                  join merchant m on m.id = t.merchant_id and m.household_id = t.household_id
                 where t.household_id = ? and t.category_source = 'NONE' and not t.is_internal
                   and m.id <> all (?)
                 group by m.id
                 order by count(*) desc, abs(sum(t.amount_minor)) desc, m.id
                 limit ?""",
                (rs, i) -> new Row(rs.getLong(1), rs.getBytes(2), rs.getBytes(3), rs.getInt(4), rs.getLong(5),
                        rs.getDate(6).toLocalDate(), rs.getBytes(7), rs.getBytes(8)),
                householdId, skipped, LIST_LIMIT);
        // Decrypts every chosen merchant's name, so only once a merchant on this page needs it.
        List<Map<String, Long>> choices = new ArrayList<>(1);
        Supplier<Map<String, Long>> byFirstWord = () -> {
            if (choices.isEmpty()) {
                choices.add(choicesByFirstWord(householdId));
            }
            return choices.getFirst();
        };
        List<Uncategorized> out = new ArrayList<>(rows.size());
        for (Row r : rows) {
            String example = r.exampleEnc() == null ? null
                    : new String(keys.decrypt(Accounts.dataKey(householdId), r.exampleEnc(),
                            Transactions.textContext(r.exampleDedup(), "description")), StandardCharsets.UTF_8);
            String name = categorizer.name(householdId, r.nameKey(), r.nameEnc());
            out.add(new Uncategorized(r.id(), name, r.count(), r.total(), r.last(), example,
                    Suggestions.suggest(name, example, byFirstWord).orElse(null)));
        }
        return new UncategorizedList(total == null ? 0 : total, out);
    }

    /**
     * The household's choices by the first word of the merchant's name; when
     * merchants sharing a first word got different categories, the most common
     * one (then the lowest id) wins, so the hint is always the same.
     */
    private Map<String, Long> choicesByFirstWord(long householdId) {
        Map<String, Map<Long, Integer>> counts = new HashMap<>();
        jdbc.query("select name_key, name_enc, category_id from merchant where household_id = ? and category_id is not null",
                rs -> {
                    String first = Suggestions.firstWord(categorizer.name(householdId, rs.getBytes(1), rs.getBytes(2)));
                    if (first != null) {
                        counts.computeIfAbsent(first, k -> new TreeMap<>()).merge(rs.getLong(3), 1, Integer::sum);
                    }
                },
                householdId);
        Map<String, Long> out = new HashMap<>();
        counts.forEach((word, byCategory) -> out.put(word, byCategory.entrySet().stream()
                .max(Map.Entry.<Long, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder())))
                .orElseThrow().getKey()));
        return out;
    }

    /**
     * The household picks a spending category for a merchant. It applies to
     * all its payments at once, past and future, and to money in from it that
     * is a refund (no bigger than the biggest payment); other money in stays
     * Wpływy. The raw texts of those transactions are deleted (they were kept
     * only until the category was known). Zdrowie marks the merchant sensitive;
     * another choice leaves only the dictionary's view. A transfer marked by hand
     * follows too, so it has the right category if it is unmarked later.
     * Returns how many transactions changed.
     */
    @Transactional
    int choose(long householdId, long merchantId, long categoryId) {
        String kind = jdbc.query("select kind from category where id = ?", (rs, i) -> rs.getString(1), categoryId)
                .stream().findFirst().orElseThrow(InvalidCategory::new);
        if (!kind.equals("SPENDING")) {
            throw new InvalidCategory();
        }
        // Zdrowie marks the merchant sensitive; another choice (e.g. undoing a wrong tap) leaves only what the
        // dictionary says, so a pharmacy stays sensitive whatever the household picks.
        boolean sensitive = categoryId == CategoryCode.HEALTH.id || jdbc.query(
                "select name_key, name_enc from merchant where id = ? and household_id = ?",
                (rs, i) -> Dictionary.match(MerchantName.normalize(categorizer.name(householdId, rs.getBytes(1),
                        rs.getBytes(2)))).map(m -> m.entry().sensitive()).orElse(false),
                merchantId, householdId).stream().findFirst().orElse(false);
        int merchants = jdbc.update("""
                update merchant set category_id = ?, is_sensitive = ?
                 where id = ? and household_id = ?""",
                categoryId, sensitive, merchantId, householdId);
        if (merchants == 0) {
            throw new NotFound();
        }
        int payments = jdbc.update("""
                update transaction
                   set category_id = ?, category_source = 'USER', counterparty_enc = null, description_enc = null
                 where merchant_id = ? and household_id = ? and amount_minor <= 0""",
                categoryId, merchantId, householdId);
        int refunds = jdbc.update("""
                update transaction
                   set category_id = ?, category_source = 'USER', counterparty_enc = null, description_enc = null
                 where merchant_id = ? and household_id = ? and amount_minor > 0
                   and amount_minor <= (select coalesce(max(-amount_minor), 0) from transaction
                                         where merchant_id = ? and household_id = ? and amount_minor < 0
                                           and not is_internal)""",
                categoryId, merchantId, householdId, merchantId, householdId);
        log.info("Household {} chose category {} for merchant {}: {} payments, {} refunds", householdId, categoryId,
                merchantId, payments, refunds);
        return payments + refunds;
    }
}
