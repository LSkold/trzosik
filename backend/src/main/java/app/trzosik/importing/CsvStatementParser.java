package app.trzosik.importing;

import app.trzosik.importing.CsvRecipe.Field;
import app.trzosik.importing.ImportException.Code;
import app.trzosik.importing.ParsedStatement.BalanceCheck;
import app.trzosik.shared.Money;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Reads a bank CSV export with a {@link CsvRecipe}. Works on bytes in memory;
 * nothing is written to disk.
 *
 * <p>Rows that don't fit the header (Millennium salary rows are shifted by a
 * column) are repaired by trying the few ways the columns could have moved and
 * keeping the one where date, amounts and currency all read correctly. A row
 * that can't be repaired stops the import, so no money is silently dropped.
 */
@Component
class CsvStatementParser {

    static final int MAX_ROWS = 20_000;
    private static final Charset WINDOWS_1250 = Charset.forName("windows-1250");

    ParsedStatement parse(byte[] file) {
        String text = fixMojibake(decode(file));
        char delimiter = detectDelimiter(text);
        List<List<String>> records = tokenize(text, delimiter);
        records.removeIf(r -> r.stream().allMatch(String::isBlank));
        if (records.isEmpty()) {
            throw new ImportException(Code.EMPTY_FILE);
        }
        Match match = findRecipe(records, delimiter)
                .orElseThrow(() -> new ImportException(Code.UNKNOWN_FORMAT));
        if (records.size() - match.headerIndex - 1 > MAX_ROWS) {
            throw new ImportException(Code.TOO_MANY_ROWS);
        }

        List<StatementRow> rows = new ArrayList<>();
        List<Integer> unreadable = new ArrayList<>();
        int repaired = 0;
        int width = match.headerWidth;
        for (int i = match.headerIndex + 1; i < records.size(); i++) {
            List<String> fields = records.get(i);
            int line = i + 1;
            StatementRow row = read(match, fields, line);
            if (row == null) {
                row = repair(match, fields, width, line);
                if (row != null) {
                    repaired++;
                }
            }
            if (row == null) {
                unreadable.add(line);
            } else {
                rows.add(row);
            }
        }
        if (!unreadable.isEmpty()) {
            throw new ImportException(Code.UNREADABLE_ROWS, unreadable.subList(0, Math.min(unreadable.size(), 20)));
        }
        if (rows.isEmpty()) {
            throw new ImportException(Code.EMPTY_FILE);
        }
        return new ParsedStatement(match.recipe, List.copyOf(rows), repaired, checkBalances(rows));
    }

    // --- decoding and tokenizing -------------------------------------------------

    /** UTF-8 (with or without BOM) if the bytes are valid UTF-8, else Windows-1250 (older Polish exports). */
    static String decode(byte[] file) {
        int start = file.length >= 3 && (file[0] & 0xff) == 0xEF && (file[1] & 0xff) == 0xBB && (file[2] & 0xff) == 0xBF ? 3 : 0;
        ByteBuffer bytes = ByteBuffer.wrap(file, start, file.length - start);
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(bytes).toString();
        } catch (CharacterCodingException e) {
            return new String(file, start, file.length - start, WINDOWS_1250);
        }
    }

    private static final Charset WINDOWS_1252 = Charset.forName("windows-1252");
    private static final java.util.regex.Pattern MOJIBAKE =
            java.util.regex.Pattern.compile("Ä[…™‡]|Å[‚¼º›„ş]|Ã³");

    /**
     * Undoes UTF-8 that was read as Windows-1252 and saved again (a file
     * opened and re-saved in Excel shows "ObciÄ…Å¼enia" for "Obciążenia").
     * Line by line, and only where such sequences appear and the repair is clean.
     */
    static String fixMojibake(String text) {
        if (!MOJIBAKE.matcher(text).find()) {
            return text;
        }
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (MOJIBAKE.matcher(lines[i]).find()) {
                lines[i] = repairLine(lines[i]);
            }
        }
        return String.join("\n", lines);
    }

    private static String repairLine(String line) {
        byte[] bytes = new byte[line.length()];
        for (int i = 0; i < line.length(); i++) {
            Integer b = CP1252_BYTE.get(line.charAt(i));
            if (b == null) {
                return line;
            }
            bytes[i] = (byte) (int) b;
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return line;
        }
    }

    /** Windows-1252 char → byte; the five unassigned bytes map to the C1 controls, as Windows does. */
    private static final Map<Character, Integer> CP1252_BYTE = new java.util.HashMap<>();

    static {
        for (int b = 0; b < 256; b++) {
            String c = new String(new byte[] {(byte) b}, WINDOWS_1252);
            CP1252_BYTE.put(c.charAt(0) == '\ufffd' ? (char) b : c.charAt(0), b);
        }
    }

    /** The most frequent of {@code , ; tab} in the first line, outside quotes. */
    static char detectDelimiter(String text) {
        int comma = 0, semicolon = 0, tab = 0;
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') quoted = !quoted;
            else if (!quoted && (c == '\n' || c == '\r')) break;
            else if (!quoted && c == ',') comma++;
            else if (!quoted && c == ';') semicolon++;
            else if (!quoted && c == '\t') tab++;
        }
        if (semicolon >= comma && semicolon >= tab && semicolon > 0) return ';';
        if (tab > comma) return '\t';
        return ',';
    }

    /** RFC 4180 style: quoted fields may hold delimiters, newlines and doubled quotes. */
    static List<List<String>> tokenize(String text, char delimiter) {
        List<List<String>> records = new ArrayList<>();
        List<String> record = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    field.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == delimiter) {
                record.add(field.toString());
                field.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                record.add(field.toString());
                field.setLength(0);
                records.add(record);
                record = new ArrayList<>();
            } else {
                field.append(c);
            }
        }
        if (field.length() > 0 || !record.isEmpty()) {
            record.add(field.toString());
            records.add(record);
        }
        return records;
    }

    // --- header and recipe -------------------------------------------------------

    private record Match(CsvRecipe recipe, int headerIndex, int headerWidth, Map<Field, Integer> index, char delimiter) {}

    /** The first of the first 10 lines whose header names hold every column of a known recipe. */
    private Optional<Match> findRecipe(List<List<String>> records, char delimiter) {
        for (int i = 0; i < Math.min(10, records.size()); i++) {
            List<String> header = records.get(i).stream().map(CsvStatementParser::normalizeHeader).toList();
            for (CsvRecipe recipe : Recipes.ALL) {
                Map<Field, Integer> index = new EnumMap<>(Field.class);
                for (Map.Entry<Field, String> col : recipe.columns().entrySet()) {
                    int at = header.indexOf(normalizeHeader(col.getValue()));
                    if (at >= 0) {
                        index.put(col.getKey(), at);
                    }
                }
                if (index.size() == recipe.columns().size()) {
                    return Optional.of(new Match(recipe, i, header.size(), index, delimiter));
                }
            }
        }
        return Optional.empty();
    }

    static String normalizeHeader(String name) {
        return name.replace("﻿", "").replace("\"", "").trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    // --- rows --------------------------------------------------------------------

    /** The row as the header says, or {@code null} if date, amount or currency don't read. */
    private StatementRow read(Match m, List<String> f, int line) {
        if (f.size() != m.headerWidth) {
            return null;
        }
        try {
            String account = clean(get(m, f, Field.ACCOUNT));
            String currency = clean(get(m, f, Field.CURRENCY)).toUpperCase(Locale.ROOT);
            if (account.isEmpty() || !currency.matches("[A-Z]{3}")) {
                return null;
            }
            LocalDate date = parseDate(m.recipe, clean(get(m, f, Field.DATE)));
            Long amount = amount(m, f);
            if (date == null || amount == null) {
                return null;
            }
            Long balance = Money.parseMinor(get(m, f, Field.BALANCE));
            return new StatementRow(line, account, date, amount, currency,
                    clean(get(m, f, Field.COUNTERPARTY_ACCOUNT)), clean(get(m, f, Field.COUNTERPARTY)),
                    clean(get(m, f, Field.DESCRIPTION)), balance);
        } catch (NumberFormatException | ArithmeticException e) {
            return null;
        }
    }

    /** Signed amount: from AMOUNT, or DEBIT (out, negative) / CREDIT (in, positive), exactly one of them set. */
    private static Long amount(Match m, List<String> f) {
        if (m.index.containsKey(Field.AMOUNT)) {
            return Money.parseMinor(get(m, f, Field.AMOUNT));
        }
        Long debit = Money.parseMinor(get(m, f, Field.DEBIT));
        Long credit = Money.parseMinor(get(m, f, Field.CREDIT));
        boolean hasDebit = debit != null && debit != 0;
        boolean hasCredit = credit != null && credit != 0;
        if (hasDebit == hasCredit) {
            return null;
        }
        return hasDebit ? -Math.abs(debit) : Math.abs(credit);
    }

    /**
     * Tries the ways a row can be shifted by a column: an unquoted delimiter
     * inside a text field (too many fields), a missing field (too few), or an
     * empty field in the wrong place (right count, wrong positions).
     */
    private StatementRow repair(Match m, List<String> f, int width, int line) {
        for (List<String> candidate : candidates(m, f, width)) {
            StatementRow row = read(m, candidate, line);
            if (row != null) {
                return row;
            }
        }
        return null;
    }

    private List<List<String>> candidates(Match m, List<String> f, int width) {
        List<List<String>> out = new ArrayList<>();
        int extra = f.size() - width;
        if (extra > 0 && extra <= 3) {
            List<Integer> order = new ArrayList<>();
            CsvRecipe.TEXT_FIELDS.stream().map(m.index::get).filter(java.util.Objects::nonNull).forEach(order::add);
            for (int i = 0; i < width; i++) if (!order.contains(i)) order.add(i);
            for (int at : order) {
                if (at + extra >= f.size()) continue;
                List<String> c = new ArrayList<>(f.subList(0, at));
                c.add(String.join(String.valueOf(m.delimiter), f.subList(at, at + extra + 1)));
                c.addAll(f.subList(at + extra + 1, f.size()));
                out.add(c);
            }
        } else if (extra < 0 && extra >= -2) {
            for (int at = 0; at <= f.size(); at++) {
                List<String> c = new ArrayList<>(f);
                for (int k = 0; k < -extra; k++) c.add(at, "");
                out.add(c);
            }
        } else if (extra == 0) {
            for (int remove = 0; remove < f.size(); remove++) {
                if (!f.get(remove).isBlank()) continue;
                for (int insert = 0; insert < f.size(); insert++) {
                    if (insert == remove) continue;
                    List<String> c = new ArrayList<>(f);
                    c.remove(remove);
                    c.add(insert, "");
                    out.add(c);
                }
            }
        }
        return out;
    }

    private static LocalDate parseDate(CsvRecipe recipe, String text) {
        for (DateTimeFormatter format : recipe.dateFormats()) {
            try {
                return LocalDate.parse(text, format);
            } catch (DateTimeParseException ignored) {
                // try the next format
            }
        }
        return null;
    }

    private static String get(Match m, List<String> f, Field field) {
        Integer at = m.index.get(field);
        return at == null || at >= f.size() ? "" : f.get(at);
    }

    private static String clean(String s) {
        return s == null ? "" : s.trim().replaceAll("\\s+", " ");
    }

    // --- balance check -----------------------------------------------------------

    /** Per account, in file order: newest-first or oldest-first running balance must add up. */
    static BalanceCheck checkBalances(List<StatementRow> rows) {
        Map<String, List<StatementRow>> byAccount = new LinkedHashMap<>();
        for (StatementRow r : rows) {
            if (r.balanceMinor() == null) {
                return BalanceCheck.NONE;
            }
            byAccount.computeIfAbsent(r.account(), k -> new ArrayList<>()).add(r);
        }
        for (List<StatementRow> list : byAccount.values()) {
            boolean newestFirst = true, oldestFirst = true;
            for (int i = 0; i + 1 < list.size(); i++) {
                StatementRow a = list.get(i), b = list.get(i + 1);
                newestFirst &= a.balanceMinor() - a.amountMinor() == b.balanceMinor();
                oldestFirst &= a.balanceMinor() + b.amountMinor() == b.balanceMinor();
            }
            if (!newestFirst && !oldestFirst) {
                return BalanceCheck.MISMATCH;
            }
        }
        return BalanceCheck.OK;
    }
}
