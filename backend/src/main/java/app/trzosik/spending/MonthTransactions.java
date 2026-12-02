package app.trzosik.spending;

import app.trzosik.category.Categorizer;
import java.sql.Date;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * The transactions behind one bar of the summary (tap a category), or the
 * month's transfers between our own accounts. Scoped by household.
 */
@Service
class MonthTransactions {

    static final int LIMIT = 500;

    /**
     * One row. {@code merchant} is null for a row with no name; {@code internalSource}
     * says why it is (or is not) a transfer: ACCOUNT, USER or null.
     */
    record Row(long id, LocalDate date, long amountMinor, String currency, Long merchantId, String merchant,
               String account, String owner, Long categoryId, boolean internal, String internalSource) {}

    private final JdbcTemplate jdbc;
    private final Categorizer categorizer;

    MonthTransactions(JdbcTemplate jdbc, Categorizer categorizer) {
        this.jdbc = jdbc;
        this.categorizer = categorizer;
    }

    /**
     * {@code internal} true: the month's transfers between own accounts
     * ({@code categoryId} ignored). Otherwise the month's other rows, of one
     * category when {@code categoryId} is given. Newest first.
     */
    List<Row> list(long householdId, YearMonth month, Long categoryId, Long ownerUserId, boolean internal) {
        record Raw(long id, LocalDate date, long amount, String currency, Long merchantId, byte[] nameKey,
                   byte[] nameEnc, String account, String owner, Long categoryId, boolean internal, String source) {}
        List<Raw> rows = jdbc.query("""
                select t.id, t.booking_date, t.amount_minor, t.currency, m.id, m.name_key, m.name_enc,
                       a.label, u.display_name, t.category_id, t.is_internal, t.internal_source
                  from transaction t
                  join account a on a.id = t.account_id and a.household_id = t.household_id
                  join app_user u on u.id = a.owner_user_id
                  left join merchant m on m.id = t.merchant_id and m.household_id = t.household_id
                 where t.household_id = ? and t.is_internal = ?
                   and t.booking_date >= ? and t.booking_date < ?
                   and (cast(? as bigint) is null or t.category_id = ?)
                   and (cast(? as bigint) is null or a.owner_user_id = ?)
                 order by t.booking_date desc, t.id desc
                 limit ?""",
                (rs, i) -> new Raw(rs.getLong(1), rs.getDate(2).toLocalDate(), rs.getLong(3), rs.getString(4),
                        (Long) rs.getObject(5), rs.getBytes(6), rs.getBytes(7), rs.getString(8), rs.getString(9),
                        (Long) rs.getObject(10), rs.getBoolean(11), rs.getString(12)),
                householdId, internal, Date.valueOf(month.atDay(1)), Date.valueOf(month.plusMonths(1).atDay(1)),
                internal ? null : categoryId, internal ? null : categoryId, ownerUserId, ownerUserId, LIMIT);
        return rows.stream()
                .map(r -> new Row(r.id(), r.date(), r.amount(), r.currency(), r.merchantId(),
                        r.merchantId() == null ? null : categorizer.name(householdId, r.nameKey(), r.nameEnc()),
                        r.account(), r.owner(), r.categoryId(), r.internal(), r.source()))
                .toList();
    }
}
