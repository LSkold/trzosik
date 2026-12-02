package app.trzosik.category;

import app.trzosik.household.Accounts;
import app.trzosik.shared.crypto.DataKeys;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Gives each transaction a merchant and a category by plain rules, the same
 * way every time (CLAUDE.md §5, "Categorization"). First match wins:
 * <ol>
 *   <li>the household's own choice for the merchant ({@code USER}); a choice of Wpływy only
 *       applies to money in, so a payment to that merchant is never income;</li>
 *   <li>the built-in {@link Dictionary} ({@code DICTIONARY});</li>
 *   <li>money in with no match → Wpływy ({@code DIRECTION});</li>
 *   <li>otherwise "Bez kategorii" ({@code NONE}), to be assigned on the screen.</li>
 * </ol>
 * A row with no usable name gets no merchant (one shared "Bez nazwy" merchant
 * would let one choice categorize unrelated rows). Works on plain text in
 * memory only; nothing here is logged.
 */
@Service
public class Categorizer {

    public enum Source { USER, DICTIONARY, DIRECTION, NONE }

    /** A transaction to categorize: its plain texts (only in memory) and amount. */
    public record Input(String counterparty, String description, long amountMinor) {
        @Override
        public String toString() {
            return "Input[hidden]";
        }
    }

    /**
     * The result; {@code merchantId} is null for a row with no usable name.
     * {@code keepTexts}: the encrypted counterparty and description are kept
     * only while the category is unknown ("Bez kategorii"), so the screen can
     * show them; then they are deleted (§7, decided 2026-12-01).
     */
    public record Assignment(Long merchantId, long categoryId, Source source) {
        public boolean keepTexts() {
            return source == Source.NONE;
        }
    }

    private record Merchant(Long id, Long categoryId) {}

    private static final Merchant NO_MERCHANT = new Merchant(null, null);

    private static final HexFormat HEX = HexFormat.of();

    private final JdbcTemplate jdbc;
    private final DataKeys keys;

    Categorizer(JdbcTemplate jdbc, DataKeys keys) {
        this.jdbc = jdbc;
        this.keys = keys;
    }

    /** Merchants and categories for these rows, in the same order. Creates merchants it has not seen. */
    public List<Assignment> assign(long householdId, List<Input> rows) {
        Map<String, Merchant> merchants = new HashMap<>();
        List<Assignment> out = new ArrayList<>(rows.size());
        for (Input row : rows) {
            MerchantName name = MerchantName.of(row.counterparty(), row.description());
            Optional<Dictionary.Match> match = Dictionary.match(name);
            if (match.isPresent()) {
                name = match.get().name();
            }
            boolean sensitive = match.map(m -> m.entry().sensitive()).orElse(false);
            MerchantName finalName = name;
            Merchant merchant = name.equals(MerchantName.UNKNOWN) ? NO_MERCHANT
                    : merchants.computeIfAbsent(name.key(), k -> findOrCreate(householdId, finalName, sensitive));
            out.add(decide(merchant, match.map(m -> m.entry().category()), row.amountMinor()));
        }
        return out;
    }

    private static Assignment decide(Merchant merchant, Optional<CategoryCode> dictionary, long amountMinor) {
        Long chosen = merchant.categoryId();
        if (chosen != null && (chosen != CategoryCode.INCOME.id || amountMinor > 0)) {
            return new Assignment(merchant.id(), chosen, Source.USER);
        }
        if (dictionary.isPresent()) {
            return new Assignment(merchant.id(), dictionary.get().id, Source.DICTIONARY);
        }
        if (amountMinor > 0) {
            return new Assignment(merchant.id(), CategoryCode.INCOME.id, Source.DIRECTION);
        }
        return new Assignment(merchant.id(), CategoryCode.UNCATEGORIZED.id, Source.NONE);
    }

    private Merchant findOrCreate(long householdId, MerchantName name, boolean sensitive) {
        byte[] key = keys.hmac(Accounts.hmacKey(householdId), "merchant:" + name.key());
        Optional<Merchant> found = find(householdId, key);
        if (found.isPresent()) {
            return found.get();
        }
        byte[] nameEnc = keys.encrypt(Accounts.dataKey(householdId), name.display().getBytes(StandardCharsets.UTF_8),
                nameContext(key));
        jdbc.update("""
                insert into merchant (household_id, name_key, name_enc, is_sensitive) values (?, ?, ?, ?)
                on conflict (household_id, name_key) do nothing""", householdId, key, nameEnc, sensitive);
        return find(householdId, key).orElseThrow();
    }

    private Optional<Merchant> find(long householdId, byte[] key) {
        return jdbc.query("select id, category_id from merchant where household_id = ? and name_key = ?",
                (rs, i) -> new Merchant(rs.getLong(1), (Long) rs.getObject(2)), householdId, key)
                .stream().findFirst();
    }

    /** The merchant's display name. */
    String name(long householdId, byte[] nameKey, byte[] nameEnc) {
        return new String(keys.decrypt(Accounts.dataKey(householdId), nameEnc, nameContext(nameKey)),
                StandardCharsets.UTF_8);
    }

    private static String nameContext(byte[] key) {
        return "merchant:" + HEX.formatHex(key);
    }
}
