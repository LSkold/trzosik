package app.trzosik.transaction;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Transfers between the household's own accounts (CLAUDE.md §6). They never
 * count as income or spending. This is the basic version (milestone 3): the
 * counterparty account number matches one of our accounts, or someone marked
 * the transaction by hand. Matching by amount and date comes in milestone 4.
 */
@Repository
public class Transfers {

    private static final Logger log = LoggerFactory.getLogger(Transfers.class);

    public static final class NotFound extends RuntimeException {}

    private final JdbcTemplate jdbc;

    Transfers(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Marks every transaction whose counterparty is one of the household's
     * accounts. Run after each import: a newly added account also marks the
     * older transfers to it. A choice made by hand is never overridden.
     * The raw texts of a transfer are deleted: nothing needs them (CLAUDE.md §7).
     * Returns how many rows were marked.
     */
    public int markOwnAccounts(long householdId) {
        int marked = jdbc.update("""
                update transaction t
                   set is_internal = true, internal_source = 'ACCOUNT',
                       counterparty_enc = null, description_enc = null
                  from account a
                 where t.household_id = ? and a.household_id = t.household_id
                   and a.number_hmac = t.counterparty_key and t.internal_source is null""",
                householdId);
        if (marked > 0) {
            log.info("Household {}: {} transactions marked as transfers between own accounts", householdId, marked);
        }
        return marked;
    }

    /** Someone says this is (or is not) a transfer between our accounts. */
    public void setInternal(long householdId, long transactionId, boolean internal) {
        int updated = jdbc.update("""
                update transaction set is_internal = ?, internal_source = 'USER',
                       counterparty_enc = case when ? then null else counterparty_enc end,
                       description_enc = case when ? then null else description_enc end
                 where id = ? and household_id = ?""",
                internal, internal, internal, transactionId, householdId);
        if (updated == 0) {
            throw new NotFound();
        }
        log.info("Household {}: transaction {} marked internal={} by hand", householdId, transactionId, internal);
    }
}
