package app.trzosik.category;

import app.trzosik.household.Accounts;
import app.trzosik.shared.crypto.DataKeys;
import app.trzosik.transaction.Transactions;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Categorizes transactions stored before categories existed (imported in
 * milestone 2). Runs at startup and does nothing once every row has a category.
 * A failure is logged (ids only) and never stops the app from starting.
 */
@Component
class CategoryBackfill implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(CategoryBackfill.class);

    private final JdbcTemplate jdbc;
    private final DataKeys keys;
    private final Categorizer categorizer;
    private final TransactionTemplate tx;

    CategoryBackfill(JdbcTemplate jdbc, DataKeys keys, Categorizer categorizer, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.keys = keys;
        this.categorizer = categorizer;
        this.tx = tx;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<Long> households = jdbc.queryForList(
                "select distinct household_id from transaction where category_source is null order by 1", Long.class);
        for (long householdId : households) {
            try {
                int n = tx.execute(s -> backfill(householdId));
                log.info("Categorized {} older transactions for household {}", n, householdId);
            } catch (RuntimeException e) {
                // No message or cause: they could carry row values (CLAUDE.md §8).
                log.error("Categorizing older transactions for household {} failed ({})", householdId,
                        e.getClass().getSimpleName());
            }
        }
    }

    int backfill(long householdId) {
        record Row(long id, long amount, byte[] dedup, byte[] counterpartyEnc, byte[] descriptionEnc) {}
        List<Row> rows = jdbc.query("""
                select id, amount_minor, dedup_key, counterparty_enc, description_enc
                  from transaction where household_id = ? and category_source is null order by id""",
                (rs, i) -> new Row(rs.getLong(1), rs.getLong(2), rs.getBytes(3), rs.getBytes(4), rs.getBytes(5)),
                householdId);
        List<Categorizer.Input> inputs = new ArrayList<>(rows.size());
        for (Row r : rows) {
            inputs.add(new Categorizer.Input(text(householdId, r.counterpartyEnc(), r.dedup(), "counterparty"),
                    text(householdId, r.descriptionEnc(), r.dedup(), "description"), r.amount()));
        }
        List<Categorizer.Assignment> assigned = categorizer.assign(householdId, inputs);
        for (int i = 0; i < rows.size(); i++) {
            Categorizer.Assignment a = assigned.get(i);
            if (a.keepTexts()) {
                jdbc.update("""
                        update transaction set merchant_id = ?, category_id = ?, category_source = ?
                         where id = ? and household_id = ?""",
                        a.merchantId(), a.categoryId(), a.source().name(), rows.get(i).id(), householdId);
            } else {
                jdbc.update("""
                        update transaction set merchant_id = ?, category_id = ?, category_source = ?,
                                               counterparty_enc = null, description_enc = null
                         where id = ? and household_id = ?""",
                        a.merchantId(), a.categoryId(), a.source().name(), rows.get(i).id(), householdId);
            }
        }
        return rows.size();
    }

    private String text(long householdId, byte[] enc, byte[] dedup, String field) {
        return enc == null ? null
                : new String(keys.decrypt(Accounts.dataKey(householdId), enc, Transactions.textContext(dedup, field)),
                        StandardCharsets.UTF_8);
    }
}
