package app.trzosik.household;

import app.trzosik.shared.crypto.DataKeys;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Bank accounts of a household (CLAUDE.md §6). Account numbers are never
 * stored: only an HMAC under the household's key, so the same number always
 * maps to the same account and can be matched against counterparties.
 */
@Repository
public class Accounts {

    public record Account(long id, String bank, String label, String ownerName) {}

    private final JdbcTemplate jdbc;
    private final DataKeys keys;

    Accounts(JdbcTemplate jdbc, DataKeys keys) {
        this.jdbc = jdbc;
        this.keys = keys;
    }

    /** The household's HMAC key name; also used for counterparties and dedup keys. */
    public static String hmacKey(long householdId) {
        return "household:" + householdId + ":hmac";
    }

    /** The household's encryption key name (names, descriptions). */
    public static String dataKey(long householdId) {
        return "household:" + householdId;
    }

    /** Spaces, dashes and a leading country code don't matter: "PL61 1090…" = "611090…". */
    public static String normalizeNumber(String number) {
        String n = number.replaceAll("[\\s\\-]", "").toUpperCase(Locale.ROOT);
        return n.matches("[A-Z]{2}\\d{10,}") ? n.substring(2) : n;
    }

    public byte[] numberHmac(long householdId, String number) {
        return keys.hmac(hmacKey(householdId), "acct:" + normalizeNumber(number));
    }

    public Optional<Account> findByNumber(long householdId, String number) {
        return jdbc.query("""
                select a.id, a.bank, a.label, u.display_name
                  from account a join app_user u on u.id = a.owner_user_id
                 where a.household_id = ? and a.number_hmac = ?""",
                (rs, i) -> new Account(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)),
                householdId, numberHmac(householdId, number)).stream().findFirst();
    }

    /**
     * Creates the account, or returns the existing one if a parallel import
     * created it first (both members confirming at the same moment).
     */
    public long create(long householdId, long ownerUserId, String bank, String label, String currency, String number) {
        byte[] hmac = numberHmac(householdId, number);
        jdbc.update("""
                insert into account (household_id, owner_user_id, bank, label, currency, number_hmac)
                values (?, ?, ?, ?, ?, ?) on conflict (household_id, number_hmac) do nothing""",
                householdId, ownerUserId, bank, label, currency, hmac);
        return jdbc.queryForObject("select id from account where household_id = ? and number_hmac = ?",
                Long.class, householdId, hmac);
    }

    public List<Account> list(long householdId) {
        return jdbc.query("""
                select a.id, a.bank, a.label, u.display_name
                  from account a join app_user u on u.id = a.owner_user_id
                 where a.household_id = ? order by a.id""",
                (rs, i) -> new Account(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4)),
                householdId);
    }
}
