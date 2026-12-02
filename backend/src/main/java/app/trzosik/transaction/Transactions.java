package app.trzosik.transaction;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Writes transactions. The unique {@code dedup_key} makes re-importing an
 * overlapping period safe: rows already stored are skipped (CLAUDE.md §5).
 */
@Repository
public class Transactions {

    /** A row ready to store: keys are HMACs, texts are already encrypted. */
    public record NewTransaction(
            long accountId,
            LocalDate bookingDate,
            long amountMinor,
            String currency,
            byte[] counterpartyKey,
            byte[] rawKey,
            byte[] counterpartyEnc,
            byte[] descriptionEnc,
            byte[] dedupKey,
            Long merchantId,
            Long categoryId,
            String categorySource) {}

    /** The AEAD context of a transaction's encrypted text: binds it to its row and field. */
    public static String textContext(byte[] dedupKey, String field) {
        return "transaction:" + HexFormat.of().formatHex(dedupKey) + ":" + field;
    }

    private final JdbcTemplate jdbc;

    Transactions(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Inserts the rows, skipping duplicates. Returns how many were new. */
    public int insertNew(long householdId, long batchId, List<NewTransaction> rows) {
        int[][] results;
        try {
            results = batchInsert(householdId, batchId, rows);
        } catch (DataAccessException e) {
            // The driver's message lists the bound values (dates, amounts). Drop it, keep only counts (CLAUDE.md §8).
            throw new IllegalStateException("Inserting " + rows.size() + " transactions for household "
                    + householdId + " failed (" + e.getClass().getSimpleName() + ")");
        }
        return Arrays.stream(results).flatMapToInt(Arrays::stream).map(n -> n > 0 ? 1 : 0).sum();
    }

    private int[][] batchInsert(long householdId, long batchId, List<NewTransaction> rows) {
        return jdbc.batchUpdate("""
                insert into transaction (household_id, account_id, import_batch_id, booking_date, amount_minor,
                                         currency, counterparty_key, raw_key, counterparty_enc, description_enc, dedup_key,
                                         merchant_id, category_id, category_source)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (dedup_key) do nothing""",
                rows, 500, (ps, r) -> {
                    ps.setLong(1, householdId);
                    ps.setLong(2, r.accountId());
                    ps.setLong(3, batchId);
                    ps.setDate(4, Date.valueOf(r.bookingDate()));
                    ps.setLong(5, r.amountMinor());
                    ps.setString(6, r.currency());
                    ps.setBytes(7, r.counterpartyKey());
                    ps.setBytes(8, r.rawKey());
                    ps.setBytes(9, r.counterpartyEnc());
                    ps.setBytes(10, r.descriptionEnc());
                    ps.setBytes(11, r.dedupKey());
                    ps.setObject(12, r.merchantId(), java.sql.Types.BIGINT);
                    ps.setObject(13, r.categoryId(), java.sql.Types.BIGINT);
                    ps.setString(14, r.categorySource());
                });
    }

    /** How many of these dedup keys are already stored for the household. */
    public int countExisting(long householdId, List<byte[]> dedupKeys) {
        return existing(householdId, dedupKeys).size();
    }

    /** The dedup keys (hex) of these that are already stored for the household. */
    public Set<String> existing(long householdId, List<byte[]> dedupKeys) {
        Set<String> found = new HashSet<>();
        if (dedupKeys.isEmpty()) {
            return found;
        }
        HexFormat hex = HexFormat.of();
        for (int from = 0; from < dedupKeys.size(); from += 1000) {
            List<byte[]> chunk = new ArrayList<>(dedupKeys.subList(from, Math.min(dedupKeys.size(), from + 1000)));
            jdbc.query(con -> {
                var ps = con.prepareStatement(
                        "select dedup_key from transaction where household_id = ? and dedup_key = any (?)");
                ps.setLong(1, householdId);
                ps.setArray(2, con.createArrayOf("bytea", chunk.toArray(new byte[0][])));
                return ps;
            }, rs -> {
                found.add(hex.formatHex(rs.getBytes(1)));
            });
        }
        return found;
    }
}
