package app.trzosik.category;

import app.trzosik.household.Accounts;
import app.trzosik.shared.crypto.DataKeys;
import app.trzosik.transaction.Transactions;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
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
    record Uncategorized(long id, String name, int count, long totalMinor, LocalDate lastDate, String example) {}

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
        List<Uncategorized> out = new ArrayList<>(rows.size());
        for (Row r : rows) {
            String example = r.exampleEnc() == null ? null
                    : new String(keys.decrypt(Accounts.dataKey(householdId), r.exampleEnc(),
                            Transactions.textContext(r.exampleDedup(), "description")), StandardCharsets.UTF_8);
            out.add(new Uncategorized(r.id(), categorizer.name(householdId, r.nameKey(), r.nameEnc()), r.count(),
                    r.total(), r.last(), example));
        }
        return new UncategorizedList(total == null ? 0 : total, out);
    }

    /**
     * The household picks a spending category for a merchant. It applies to
     * all its payments at once, past and future, and to money in from it that
     * is a refund (no bigger than the biggest payment); other money in stays
     * Wpływy. The raw texts of those transactions are deleted (they were kept
     * only until the category was known). Zdrowie marks the merchant sensitive.
     * Returns how many transactions changed.
     */
    @Transactional
    int choose(long householdId, long merchantId, long categoryId) {
        String kind = jdbc.query("select kind from category where id = ?", (rs, i) -> rs.getString(1), categoryId)
                .stream().findFirst().orElseThrow(InvalidCategory::new);
        if (!kind.equals("SPENDING")) {
            throw new InvalidCategory();
        }
        int merchants = jdbc.update("""
                update merchant set category_id = ?, is_sensitive = is_sensitive or ?
                 where id = ? and household_id = ?""",
                categoryId, categoryId == CategoryCode.HEALTH.id, merchantId, householdId);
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
