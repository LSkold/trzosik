package app.trzosik.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TotpTest {

    /** RFC 6238 appendix B, SHA-1 key. */
    static final byte[] RFC_KEY = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

    @ParameterizedTest
    @CsvSource({
        "59, 94287082",
        "1111111109, 07081804",
        "1111111111, 14050471",
        "1234567890, 89005924",
        "2000000000, 69279037",
        "20000000000, 65353130"
    })
    void matchesRfc6238Vectors(long time, String expected) {
        assertThat(Totp.code(RFC_KEY, Totp.step(time), 8)).isEqualTo(expected);
        assertThat(Totp.code(RFC_KEY, Totp.step(time), 6)).isEqualTo(expected.substring(2));
    }

    @Test
    void acceptsOneStepOfClockDriftButNotTwo() {
        long t = 1_111_111_111L;
        String code = Totp.code(RFC_KEY, Totp.step(t), 6);
        assertThat(Totp.verify(RFC_KEY, code, t + 30, 0)).isPresent();
        assertThat(Totp.verify(RFC_KEY, code, t - 30, 0)).isPresent();
        assertThat(Totp.verify(RFC_KEY, code, t + 60, 0)).isEmpty();
    }

    @Test
    void rejectsAReusedStep() {
        long t = 1_111_111_111L;
        String code = Totp.code(RFC_KEY, Totp.step(t), 6);
        long used = Totp.verify(RFC_KEY, code, t, 0).orElseThrow();
        assertThat(Totp.verify(RFC_KEY, code, t, used)).isEmpty();
    }

    @Test
    void rejectsMalformedCodes() {
        assertThat(Totp.verify(RFC_KEY, "12345", 59, 0)).isEmpty();
        assertThat(Totp.verify(RFC_KEY, "abcdef", 59, 0)).isEmpty();
        assertThat(Totp.verify(RFC_KEY, null, 59, 0)).isEmpty();
    }

    @Test
    void base32MatchesRfc4648() {
        assertThat(Totp.base32("foobar".getBytes(StandardCharsets.US_ASCII))).isEqualTo("MZXW6YTBOI");
        assertThat(Totp.base32(RFC_KEY)).isEqualTo("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ");
    }
}
