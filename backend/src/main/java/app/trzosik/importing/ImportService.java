package app.trzosik.importing;

import app.trzosik.category.Categorizer;
import app.trzosik.household.Accounts;
import app.trzosik.importing.ImportException.Code;
import app.trzosik.shared.crypto.DataKeys;
import app.trzosik.shared.crypto.Hashing;
import app.trzosik.transaction.Transactions;
import app.trzosik.transaction.Transfers;
import app.trzosik.transaction.Transactions.NewTransaction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Import flow (CLAUDE.md §5): read the file in memory → preview → confirm.
 * The file is never stored; only its SHA-256 is kept, to refuse it a second
 * time. Logs carry ids and counts only, never amounts or names (§8).
 */
@Service
class ImportService {

    private static final Logger log = LoggerFactory.getLogger(ImportService.class);
    private static final HexFormat HEX = HexFormat.of();
    static final int SAMPLE_ROWS = 5;

    // --- what the screen gets ---

    record AccountPreview(String ref, String last4, boolean known, String label, String currency, int rows,
                          long incomeMinor, long spendingMinor, int duplicates) {}

    record RowPreview(String accountRef, LocalDate date, long amountMinor, String currency,
                      String counterparty, String description) {}

    record Preview(String token, String bank, LocalDate periodFrom, LocalDate periodTo, int rowCount,
                   int repairedRows, String balanceCheck, List<AccountPreview> accounts, List<RowPreview> sample) {}

    record Result(long batchId, int added, int duplicates) {}

    record Batch(long id, String bank, LocalDate periodFrom, LocalDate periodTo, int rowCount, int addedCount,
                 java.time.Instant createdAt) {}

    private final CsvStatementParser parser;
    private final ImportPreviews previews;
    private final Accounts accounts;
    private final Transactions transactions;
    private final DataKeys keys;
    private final Categorizer categorizer;
    private final Transfers transfers;
    private final JdbcTemplate jdbc;

    ImportService(CsvStatementParser parser, ImportPreviews previews, Accounts accounts,
                  Transactions transactions, DataKeys keys, Categorizer categorizer, Transfers transfers,
                  JdbcTemplate jdbc) {
        this.parser = parser;
        this.previews = previews;
        this.accounts = accounts;
        this.transactions = transactions;
        this.keys = keys;
        this.categorizer = categorizer;
        this.transfers = transfers;
        this.jdbc = jdbc;
    }

    Preview preview(long householdId, long userId, byte[] file) {
        if (file == null || file.length == 0) {
            throw new ImportException(Code.EMPTY_FILE);
        }
        String sha = sha256(file);
        if (alreadyImported(householdId, sha)) {
            throw new ImportException(Code.ALREADY_IMPORTED);
        }
        ParsedStatement statement = parser.parse(file);
        String token = Hashing.randomToken(24);
        previews.put(token, householdId, userId, sha, statement);

        Map<String, List<StatementRow>> byAccount = byAccount(statement.rows());
        Map<String, String> refs = refs(byAccount);
        List<AccountPreview> accountPreviews = new ArrayList<>();
        for (Map.Entry<String, List<StatementRow>> e : byAccount.entrySet()) {
            List<StatementRow> rows = e.getValue();
            Optional<Accounts.Account> known = accounts.findByNumber(householdId, e.getKey());
            int duplicates = known
                    .map(a -> transactions.countExisting(householdId,
                            prepare(householdId, a.id(), rows, false).stream().map(NewTransaction::dedupKey).toList()))
                    .orElse(0);
            accountPreviews.add(new AccountPreview(refs.get(e.getKey()), last4(e.getKey()), known.isPresent(),
                    known.map(Accounts.Account::label).orElse(statement.recipe().bankLabel()),
                    rows.getFirst().currency(),
                    rows.size(),
                    rows.stream().mapToLong(StatementRow::amountMinor).filter(a -> a > 0).sum(),
                    -rows.stream().mapToLong(StatementRow::amountMinor).filter(a -> a < 0).sum(),
                    duplicates));
        }
        List<RowPreview> sample = statement.rows().stream().limit(SAMPLE_ROWS)
                .map(r -> new RowPreview(refs.get(r.account()), r.date(), r.amountMinor(), r.currency(),
                        r.counterparty(), r.description()))
                .toList();
        log.info("Import preview for household {}: {} rows, {} accounts, {} repaired, balance {}",
                householdId, statement.rows().size(), byAccount.size(), statement.repairedRows(), statement.balanceCheck());
        return new Preview(token, statement.recipe().bankLabel(), from(statement), to(statement),
                statement.rows().size(), statement.repairedRows(), statement.balanceCheck().name(),
                accountPreviews, sample);
    }

    /** Stores the previewed rows. {@code labels} names new accounts by their preview ref. */
    @Transactional
    Result confirm(long householdId, long userId, String token, Map<String, String> labels) {
        ImportPreviews.Pending pending = previews.take(token, householdId)
                .orElseThrow(() -> new ImportException(Code.PREVIEW_EXPIRED));
        ParsedStatement statement = pending.statement();
        long batchId;
        try {
            batchId = jdbc.queryForObject("""
                    insert into import_batch (household_id, created_by, recipe, file_sha256, period_from, period_to,
                                              row_count, added_count)
                    values (?, ?, ?, ?, ?, ?, ?, 0) returning id""",
                    Long.class, householdId, userId, statement.recipe().name(), pending.sha256(),
                    from(statement), to(statement), statement.rows().size());
        } catch (DuplicateKeyException e) {
            throw new ImportException(Code.ALREADY_IMPORTED);
        }

        Map<String, List<StatementRow>> byAccount = byAccount(statement.rows());
        Map<String, String> refs = refs(byAccount);
        List<NewTransaction> rows = new ArrayList<>();
        int created = 0;
        for (Map.Entry<String, List<StatementRow>> e : byAccount.entrySet()) {
            Optional<Accounts.Account> known = accounts.findByNumber(householdId, e.getKey());
            long accountId;
            if (known.isPresent()) {
                accountId = known.get().id();
            } else {
                String label = label(labels.get(refs.get(e.getKey())), statement.recipe().bankLabel());
                accountId = accounts.create(householdId, userId, statement.recipe().bank(), label,
                        e.getValue().getFirst().currency(), e.getKey());
                created++;
            }
            rows.addAll(prepare(householdId, accountId, e.getValue(), true));
        }
        int added = transactions.insertNew(householdId, batchId, rows);
        transfers.markOwnAccounts(householdId);
        categorizer.recheckRefunds(householdId);   // a transfer is not a payment a refund can match
        jdbc.update("update import_batch set added_count = ? where id = ? and household_id = ?",
                added, batchId, householdId);
        int total = statement.rows().size();
        log.info("Import batch {} for household {}: {} rows, {} added, {} new accounts",
                batchId, householdId, total, added, created);
        return new Result(batchId, added, total - added);
    }

    List<Batch> batches(long householdId) {
        return jdbc.query("""
                select id, recipe, period_from, period_to, row_count, added_count, created_at
                  from import_batch where household_id = ? order by created_at desc, id desc limit 24""",
                (rs, i) -> new Batch(rs.getLong(1), bankLabel(rs.getString(2)), rs.getDate(3).toLocalDate(),
                        rs.getDate(4).toLocalDate(), rs.getInt(5), rs.getInt(6),
                        rs.getTimestamp(7).toInstant()),
                householdId);
    }

    // --- keys and encryption ---

    /**
     * HMAC keys for each row and, when storing, its merchant, category and
     * encrypted texts. The dedup key is HMAC(account, date, amount, raw_key,
     * ordinal of identical rows that day), so two equal coffees on one day
     * stay two rows, and re-imports match.
     */
    private List<NewTransaction> prepare(long householdId, long accountId, List<StatementRow> rows, boolean store) {
        String hk = Accounts.hmacKey(householdId);
        Map<String, Integer> ordinals = new HashMap<>();
        List<byte[]> rawKeys = new ArrayList<>(rows.size());
        List<byte[]> dedupKeys = new ArrayList<>(rows.size());
        for (StatementRow r : rows) {
            byte[] rawKey = keys.hmac(hk, "raw:" + norm(r.counterparty()) + "\u001f" + norm(r.description()));
            String base = accountId + "|" + r.date() + "|" + r.amountMinor() + "|" + HEX.formatHex(rawKey);
            int ordinal = ordinals.merge(base, 1, Integer::sum);
            rawKeys.add(rawKey);
            dedupKeys.add(keys.hmac(hk, "dedup:" + base + "|" + ordinal));
        }
        // Only rows not stored yet are categorized, so a re-import creates no merchants for skipped duplicates.
        List<Integer> fresh = new ArrayList<>();
        List<Categorizer.Assignment> categories = new ArrayList<>();
        if (store) {
            Set<String> stored = transactions.existing(householdId, dedupKeys);
            for (int i = 0; i < rows.size(); i++) {
                if (!stored.contains(HEX.formatHex(dedupKeys.get(i)))) {
                    fresh.add(i);
                }
            }
            categories = categorizer.assign(householdId, fresh.stream()
                    .map(i -> new Categorizer.Input(rows.get(i).counterparty(), rows.get(i).description(),
                            rows.get(i).amountMinor()))
                    .toList());
        }
        List<NewTransaction> out = new ArrayList<>(rows.size());
        for (int f = 0; f < fresh.size(); f++) {
            int i = fresh.get(f);
            StatementRow r = rows.get(i);
            byte[] dedupKey = dedupKeys.get(i);
            Categorizer.Assignment a = categories.get(f);
            byte[] counterpartyEnc = null;
            byte[] descriptionEnc = null;
            if (a.keepTexts()) {
                counterpartyEnc = encrypt(householdId, r.counterparty(), Transactions.textContext(dedupKey, "counterparty"));
                descriptionEnc = encrypt(householdId, r.description(), Transactions.textContext(dedupKey, "description"));
            }
            out.add(new NewTransaction(accountId, r.date(), r.amountMinor(), r.currency(),
                    counterpartyKey(householdId, r), rawKeys.get(i), counterpartyEnc, descriptionEnc, dedupKey,
                    a.merchantId(), a.categoryId(), a.source().name()));
        }
        if (!store) {
            for (int i = 0; i < rows.size(); i++) {
                StatementRow r = rows.get(i);
                out.add(new NewTransaction(accountId, r.date(), r.amountMinor(), r.currency(), null, rawKeys.get(i),
                        null, null, dedupKeys.get(i), null, null, null));
            }
        }
        return out;
    }

    /** The counterparty's account number when there is one (matches our own accounts' HMAC), else its name. */
    private byte[] counterpartyKey(long householdId, StatementRow r) {
        String digits = r.counterpartyAccount().replaceAll("\\D", "");
        if (digits.length() >= 10) {
            return accounts.numberHmac(householdId, r.counterpartyAccount());
        }
        if (!r.counterparty().isBlank()) {
            return keys.hmac(Accounts.hmacKey(householdId), "name:" + norm(r.counterparty()));
        }
        return null;
    }

    private byte[] encrypt(long householdId, String text, String context) {
        return text == null || text.isBlank()
                ? null
                : keys.encrypt(Accounts.dataKey(householdId), text.getBytes(StandardCharsets.UTF_8), context);
    }

    // --- helpers ---

    private boolean alreadyImported(long householdId, String sha) {
        Integer n = jdbc.queryForObject("select count(*) from import_batch where household_id = ? and file_sha256 = ?",
                Integer.class, householdId, sha);
        return n != null && n > 0;
    }

    private static Map<String, List<StatementRow>> byAccount(List<StatementRow> rows) {
        Map<String, List<StatementRow>> map = new LinkedHashMap<>();
        for (StatementRow r : rows) {
            map.computeIfAbsent(Accounts.normalizeNumber(r.account()), k -> new ArrayList<>()).add(r);
        }
        return map;
    }

    /** Short refs ("a1", "a2") so account numbers never travel to the screen. */
    private static Map<String, String> refs(Map<String, List<StatementRow>> byAccount) {
        Map<String, String> refs = new HashMap<>();
        int i = 1;
        for (String number : byAccount.keySet()) {
            refs.put(number, "a" + i++);
        }
        return refs;
    }

    private static String last4(String number) {
        String n = Accounts.normalizeNumber(number);
        return n.length() <= 4 ? n : n.substring(n.length() - 4);
    }

    private static String label(String requested, String fallback) {
        String l = requested == null ? "" : requested.trim().replaceAll("\\s+", " ");
        if (l.isEmpty()) {
            return fallback;
        }
        return l.length() > 40 ? l.substring(0, 40) : l;
    }

    private static String bankLabel(String recipe) {
        return Recipes.ALL.stream().filter(r -> r.name().equals(recipe)).findFirst()
                .map(CsvRecipe::bankLabel).orElse(recipe);
    }

    private static LocalDate from(ParsedStatement s) {
        return s.rows().stream().map(StatementRow::date).min(Comparator.naturalOrder()).orElseThrow();
    }

    private static LocalDate to(ParsedStatement s) {
        return s.rows().stream().map(StatementRow::date).max(Comparator.naturalOrder()).orElseThrow();
    }

    static String norm(String s) {
        return s == null ? "" : s.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
    }

    private static String sha256(byte[] file) {
        try {
            return HEX.formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
