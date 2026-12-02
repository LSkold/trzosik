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
 *   <li>the household's own choice for the merchant ({@code USER}, a spending category);</li>
 *   <li>the built-in {@link Dictionary} ({@code DICTIONARY});</li>
 *   <li>money in → Wpływy ({@code DIRECTION}), unless it is a refund: no bigger than the
 *       biggest payment to a merchant with a category from 1 or 2;</li>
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
        /** Only "Bez kategorii" with a merchant: a nameless row can't be assigned, so its texts would never go. */
        public boolean keepTexts() {
            return source == Source.NONE && merchantId != null;
        }
    }

    record Merchant(Long id, Long categoryId) {}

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
        List<Merchant> rowMerchants = new ArrayList<>(rows.size());
        List<Optional<CategoryCode>> rowDictionary = new ArrayList<>(rows.size());
        // The biggest payment to each merchant, stored or in these rows: it decides what a refund can be.
        Map<Long, Long> biggestPayment = new HashMap<>();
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
            rowMerchants.add(merchant);
            rowDictionary.add(match.map(m -> m.entry().category()));
            if (merchant.id() != null) {
                biggestPayment.computeIfAbsent(merchant.id(), id -> storedBiggestPayment(householdId, id));
                if (row.amountMinor() < 0) {
                    biggestPayment.merge(merchant.id(), -row.amountMinor(), Math::max);
                }
            }
        }
        List<Assignment> out = new ArrayList<>(rows.size());
        for (int i = 0; i < rows.size(); i++) {
            Merchant m = rowMerchants.get(i);
            long biggest = m.id() == null ? 0 : biggestPayment.get(m.id());
            out.add(decide(m, rowDictionary.get(i), rows.get(i).amountMinor(), biggest));
        }
        return out;
    }

    /**
     * Money out: the household's choice, else the dictionary, else Bez kategorii.
     * Money in: a refund (the merchant's category) only when it is no bigger
     * than the biggest payment to that merchant, so a salary from a company in
     * the dictionary is still income; otherwise Wpływy.
     */
    static Assignment decide(Merchant merchant, Optional<CategoryCode> dictionary, long amountMinor,
                             long biggestPayment) {
        Long category = merchant.categoryId();
        Source source = Source.USER;
        if (category == null && dictionary.isPresent()) {
            category = dictionary.get().id;
            source = Source.DICTIONARY;
        }
        if (amountMinor > 0) {
            return category != null && amountMinor <= biggestPayment
                    ? new Assignment(merchant.id(), category, source)
                    : new Assignment(merchant.id(), CategoryCode.INCOME.id, Source.DIRECTION);
        }
        return category != null
                ? new Assignment(merchant.id(), category, source)
                : new Assignment(merchant.id(), CategoryCode.UNCATEGORIZED.id, Source.NONE);
    }

    private long storedBiggestPayment(long householdId, long merchantId) {
        Long max = jdbc.queryForObject("""
                select max(-amount_minor) from transaction
                 where household_id = ? and merchant_id = ? and amount_minor < 0 and not is_internal""", Long.class, householdId, merchantId);
        return max == null ? 0 : max;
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
    public String name(long householdId, byte[] nameKey, byte[] nameEnc) {
        return new String(keys.decrypt(Accounts.dataKey(householdId), nameEnc, nameContext(nameKey)),
                StandardCharsets.UTF_8);
    }

    private static String nameContext(byte[] key) {
        return "merchant:" + HEX.formatHex(key);
    }
    /**
     * Decides again, for all money in of the household, whether it is a refund
     * (CLAUDE.md §5): a merchant with a category (the household's choice, else
     * the dictionary's) and no bigger than the biggest payment to it that is not
     * a transfer between our own accounts. Run after transfers change (an
     * import, or a mark by hand), since that can move the biggest payment.
     * Transfers themselves are left as they are. Returns how many rows changed.
     */
    public int recheckRefunds(long householdId) {
        return jdbc.update("""
                with pay as (
                    select merchant_id, max(-amount_minor) as biggest from transaction
                     where household_id = ? and amount_minor < 0 and not is_internal and merchant_id is not null
                     group by merchant_id),
                dict as (
                    select distinct on (merchant_id) merchant_id, category_id from transaction
                     where household_id = ? and category_source = 'DICTIONARY' and amount_minor < 0
                     order by merchant_id, id),
                decided as (
                    select t.id,
                           case when coalesce(m.category_id, d.category_id) is not null
                                     and t.amount_minor <= coalesce(p.biggest, 0)
                                then coalesce(m.category_id, d.category_id) else ? end as category_id,
                           case when coalesce(m.category_id, d.category_id) is not null
                                     and t.amount_minor <= coalesce(p.biggest, 0)
                                then case when m.category_id is not null then 'USER' else 'DICTIONARY' end
                                else 'DIRECTION' end as category_source
                      from transaction t
                      join merchant m on m.id = t.merchant_id and m.household_id = t.household_id
                      left join dict d on d.merchant_id = t.merchant_id
                      left join pay p on p.merchant_id = t.merchant_id
                     where t.household_id = ? and t.amount_minor > 0 and not t.is_internal
                       and t.category_source in ('USER', 'DICTIONARY', 'DIRECTION'))
                update transaction t
                   set category_id = x.category_id, category_source = x.category_source,
                       counterparty_enc = null, description_enc = null
                  from decided x
                 where t.id = x.id and t.household_id = ?
                   and (t.category_id, t.category_source) is distinct from (x.category_id, x.category_source)""",
                householdId, householdId, CategoryCode.INCOME.id, householdId, householdId);
    }
}
