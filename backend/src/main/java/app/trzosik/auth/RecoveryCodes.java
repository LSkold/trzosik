package app.trzosik.auth;

import app.trzosik.shared.crypto.Hashing;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** One-time backup codes, e.g. {@code K7QX2-M9PWD}. Only their SHA-256 is stored. */
final class RecoveryCodes {

    static final int COUNT = 10;
    /** No 0/O, 1/I: easy to read from a note. 32 symbols, 10 per code = 50 bits. */
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private RecoveryCodes() {}

    static List<String> generate() {
        List<String> codes = new ArrayList<>(COUNT);
        for (int i = 0; i < COUNT; i++) {
            StringBuilder sb = new StringBuilder();
            for (int j = 0; j < 10; j++) {
                if (j == 5) {
                    sb.append('-');
                }
                sb.append(ALPHABET.charAt(Hashing.random().nextInt(ALPHABET.length())));
            }
            codes.add(sb.toString());
        }
        return codes;
    }

    static String normalize(String code) {
        return code == null ? "" : code.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
    }

    static String hash(String code) {
        return Hashing.sha256Hex(normalize(code));
    }

    static boolean looksLikeRecoveryCode(String input) {
        return normalize(input).length() == 10;
    }
}
