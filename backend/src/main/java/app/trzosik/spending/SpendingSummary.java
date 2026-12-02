package app.trzosik.spending;

import app.trzosik.category.CategoryCode;
import java.sql.Date;
import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * The month summary for the Wydatki screen (CLAUDE.md §4.1): income, spending,
 * what's left, spending per category and at most one computed fact. Transfers
 * between our own accounts never count. All queries are scoped by household.
 * Only PLN rows count (all our accounts are in PLN; other currencies would need
 * conversion and are left out rather than added up wrongly).
 */
@Service
class SpendingSummary {

    static final ZoneId ZONE = ZoneId.of("Europe/Warsaw");

    /** A category increase is a fact only when it is at least this much... */
    static final long FACT_MIN_INCREASE_MINOR = 5_000;
    /** ...and at least this many percent of the previous month. */
    static final int FACT_MIN_PERCENT = 10;

    /**
     * Net spending of a category in the month, biggest first. Negative when its
     * refunds were bigger than its payments, so the bars always add up to the
     * spending total.
     */
    record CategoryTotal(long id, String code, String name, long amountMinor) {}

    /** "Zakupy online +12% względem października": spending in a category grew vs the previous month. */
    record Fact(long categoryId, String name, long currentMinor, long previousMinor, int percent, YearMonth previousMonth) {}

    record Member(long userId, String name) {}

    record Summary(YearMonth month, Long ownerUserId, long incomeMinor, long spendingMinor, long leftMinor,
                   Integer usedPercent, List<CategoryTotal> categories, Fact fact, List<YearMonth> months,
                   List<Member> members) {}

    private final JdbcTemplate jdbc;
    private final Clock clock;

    SpendingSummary(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * {@code month} null: this month if it has transactions, else the latest
     * month that has. {@code ownerUserId} null: the whole household.
     */
    Summary summary(long householdId, YearMonth month, Long ownerUserId) {
        List<YearMonth> months = months(householdId);
        YearMonth current = YearMonth.now(clock.withZone(ZONE));
        YearMonth m = month != null ? month
                : months.isEmpty() || months.contains(current) ? current : months.getFirst();

        Map<Long, Totals> now = totals(householdId, m, ownerUserId);
        long income = now.values().stream().filter(t -> t.kind.equals("INCOME")).mapToLong(t -> t.sum).sum();
        long spending = -now.values().stream().filter(t -> !t.kind.equals("INCOME")).mapToLong(t -> t.sum).sum();
        List<CategoryTotal> categories = now.values().stream()
                .filter(t -> !t.kind.equals("INCOME") && t.sum != 0)
                .map(t -> new CategoryTotal(t.id, t.code, t.name, -t.sum))
                .sorted(Comparator.comparingLong(CategoryTotal::amountMinor).reversed()
                        .thenComparingLong(CategoryTotal::id))
                .toList();
        Integer used = income > 0 ? (int) Math.round(Math.max(spending, 0) * 100.0 / income) : null;
        Fact fact = fact(categories, totals(householdId, m.minusMonths(1), ownerUserId), m.minusMonths(1));
        return new Summary(m, ownerUserId, income, spending, income - spending, used, categories, fact, months,
                members(householdId));
    }

    /** The biggest increase that passes both thresholds; "Bez kategorii" is not a fact. */
    static Fact fact(List<CategoryTotal> current, Map<Long, Totals> previous, YearMonth previousMonth) {
        Fact best = null;
        for (CategoryTotal c : current) {
            if (c.id() == CategoryCode.UNCATEGORIZED.id) {
                continue;
            }
            Totals p = previous.get(c.id());
            long before = p == null ? 0 : -p.sum;
            if (before <= 0) {
                continue;   // nothing to compare with
            }
            long increase = c.amountMinor() - before;
            if (increase < FACT_MIN_INCREASE_MINOR || increase * 100 < before * FACT_MIN_PERCENT) {
                continue;
            }
            if (best == null || increase > best.currentMinor() - best.previousMinor()) {
                best = new Fact(c.id(), c.name(), c.amountMinor(), before,
                        (int) Math.round(increase * 100.0 / before), previousMonth);
            }
        }
        return best;
    }

    /** Sum of amounts per category; negative = money out. */
    record Totals(long id, String code, String name, String kind, long sum) {}

    Map<Long, Totals> totals(long householdId, YearMonth month, Long ownerUserId) {
        Map<Long, Totals> out = new HashMap<>();
        jdbc.query("""
                select c.id, c.code, c.name_pl, c.kind, sum(t.amount_minor)
                  from transaction t
                  join account a on a.id = t.account_id and a.household_id = t.household_id
                  -- Rows not categorized yet (e.g. waiting for CategoryBackfill) still count, by direction.
                  join category c on c.id = coalesce(t.category_id, case when t.amount_minor > 0 then ? else ? end)
                 where t.household_id = ? and not t.is_internal and t.currency = 'PLN'
                   and t.booking_date >= ? and t.booking_date < ?
                   and (cast(? as bigint) is null or a.owner_user_id = ?)
                 group by c.id, c.code, c.name_pl, c.kind""",
                rs -> {
                    out.put(rs.getLong(1), new Totals(rs.getLong(1), rs.getString(2), rs.getString(3),
                            rs.getString(4), rs.getLong(5)));
                },
                CategoryCode.INCOME.id, CategoryCode.UNCATEGORIZED.id,
                householdId, Date.valueOf(month.atDay(1)), Date.valueOf(month.plusMonths(1).atDay(1)),
                ownerUserId, ownerUserId);
        return out;
    }

    /** Months that have transactions, newest first (for the month switcher). */
    List<YearMonth> months(long householdId) {
        List<YearMonth> out = new ArrayList<>();
        jdbc.query("""
                select distinct date_trunc('month', booking_date)::date as m from transaction
                 where household_id = ? and not is_internal and currency = 'PLN' order by m desc""",
                rs -> {
                    out.add(YearMonth.from(rs.getDate(1).toLocalDate()));
                },
                householdId);
        return out;
    }

    List<Member> members(long householdId) {
        return jdbc.query("select id, display_name from app_user where household_id = ? order by id",
                (rs, i) -> new Member(rs.getLong(1), rs.getString(2)), householdId);
    }
}
