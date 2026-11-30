package app.trzosik.auth;

import java.io.ByteArrayOutputStream;
import java.time.Instant;

/** Test helper: plays the authenticator app. */
public final class TotpCodes {

    private TotpCodes() {}

    public static String at(String base32Secret, Instant when) {
        return Totp.code(decode(base32Secret), Totp.step(when.getEpochSecond()), Totp.DIGITS);
    }

    static byte[] decode(String base32) {
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int buffer = 0;
        int bits = 0;
        for (char c : base32.toCharArray()) {
            buffer = (buffer << 5) | alphabet.indexOf(c);
            bits += 5;
            if (bits >= 8) {
                out.write((buffer >> (bits - 8)) & 0xff);
                bits -= 8;
            }
        }
        return out.toByteArray();
    }
}
