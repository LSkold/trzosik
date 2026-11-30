package app.trzosik.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class RecoveryCodesTest {

    @Test
    void generatesTenDistinctReadableCodes() {
        List<String> codes = RecoveryCodes.generate();
        assertThat(codes).hasSize(10).doesNotHaveDuplicates();
        assertThat(codes).allMatch(c -> c.matches("[A-HJ-NP-Z2-9]{5}-[A-HJ-NP-Z2-9]{5}"));
    }

    @Test
    void hashIgnoresCaseSpacesAndDash() {
        assertThat(RecoveryCodes.hash("abcde-fghjk")).isEqualTo(RecoveryCodes.hash("ABCDE FGHJK"));
        assertThat(RecoveryCodes.looksLikeRecoveryCode("abcde-fghjk")).isTrue();
        assertThat(RecoveryCodes.looksLikeRecoveryCode("123456")).isFalse();
    }
}
